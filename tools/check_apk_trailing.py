#!/usr/bin/env python3
"""APK 尾部残余检测（G-19 的精确口径）。

背景：AGP 增量打包在特定序列下会写出「内容正确但多出 ~500 KB 残余字节」的 APK
（r1/r4 都撞过：正常 ~570 KB，异常件 1,046,528 / 1,070,802 / 1,107,030 B）。旧口径用
「文件大小 − Σcompress − 字段开销」估算，会把正常的 v2 签名块（4 KB，zipalign 产物）
误算成残余。这里按 zip 结构精确计算两处残余：

  residual_after_cd = filesize - (EOCD offset + EOCD 长度)
  residual_before_cd = cd_offset - last_entry_end - signing_block_size
  inner_gap         = Σ 相邻条目之间的空洞（按本地头偏移排序后累计）

任一 > 64 KB 即 FAIL（历史异常件残余 477–537 KB；正常件三处都是 0）。

inner_gap 是 2026-12-09 补的口径：zipflinger 的旧字节这次被写成了**条目之间的空洞**（r6 实测：
正常件 570 KB，异常件 1,160,672 B，而 after_cd / before_cd 都是 0 —— 547,506 B 全在
`classes.dex` 与 `classes6.dex` 之间）。只算「最后条目 → 中央目录」会漏掉这种形态。

uncompressed_entries 是 2026-12-10 补的第三个口径（BACKLOG-r6 §七 T1）：AGP 偶发把大条目
**整段 STORED（未压缩）**写出（异常件 ~1.13 MB，inner_gap/after_cd/before_cd 全 0），
旧口径完全看不见。判据：除 `resources.arsc` 外（AGP 自 API 30 起合法地 STORED arsc，
正常件实测 csize==usize==110,564 B），任何未压缩体 ≥ 4 KB 且 csize ≥ usize
（没压或压不动）的条目都计入；4 KB 阈值依据：正常件最小的大条目 `classes.dex`
未压缩 39,312 B ≫ 4 KB，而 STORED 的零碎文件都远小于 4 KB，正常件该计数恒为 0。
出现任一即 FAIL，输出字段 `uncompressed_entries=<条数>/<总字节>`。

用法: check_apk_trailing.py <apk>...   → 0 干净 / 1 有残余 / 2 用法或解析错误
"""
import struct
import sys

EOCD_SIG = b"PK\x05\x06"
CD_SIG = b"PK\x01\x02"
SIG_BLOCK_MAGIC = b"APK Sig Block 42"
LIMIT = 64 * 1024
# STORED 大条目判据：resources.arsc 豁免（AGP 合法 STORED），未压缩体 ≥ 4 KB 才算异常
ARSC_EXEMPT = "resources.arsc"
UNCOMPRESSED_MIN = 4 * 1024


def eocd_offset(data):
    # EOCD 至少 22 字节，注释最长 65535 → 只在尾部 64 KB + 22 里找
    window = min(len(data), 0xFFFF + 22)
    start = len(data) - window
    pos = data.rfind(EOCD_SIG, start)
    if pos < 0:
        raise ValueError("找不到 EOCD（不是 zip/apk？）")
    return pos


def main(argv):
    if not argv:
        print("usage: check_apk_trailing.py <apk>...", file=sys.stderr)
        return 2
    bad = 0
    for path in argv:
        try:
            data = open(path, "rb").read()
        except OSError as error:
            print("ERROR %s: %s" % (path, error), file=sys.stderr)
            return 2
        try:
            eocd = eocd_offset(data)
        except ValueError as error:
            print("ERROR %s: %s" % (path, error), file=sys.stderr)
            return 2
        # EOCD: sig(4) disk(2) cd_disk(2) n_disk(2) n_total(2) cd_size(4) cd_offset(4) comment_len(2)
        _, _, _, _, _, cd_size, cd_offset, comment_len = struct.unpack(
            "<IHHHHIIH", data[eocd:eocd + 22])
        eocd_end = eocd + 22 + comment_len
        residual_after_cd = len(data) - eocd_end

        last_entry_end = 0
        spans = []
        pos = cd_offset
        while pos + 46 <= len(data) and data[pos:pos + 4] == CD_SIG:
            (name_len, extra_len, comment_len_cd, disk_start) = struct.unpack(
                "<HHHH", data[pos + 28:pos + 36])
            local_offset = struct.unpack("<I", data[pos + 42:pos + 46])[0]
            # 本地头：sig(4) ver(2) flag(2) method(2) time(2) date(2) crc(4) csize(4) usize(4)
            #         name_len(2) extra_len(2)
            if data[local_offset:local_offset + 4] != b"PK\x03\x04":
                raise ValueError("条目 %r 的本地头损坏" % data[pos + 46:pos + 46 + name_len])
            lh_name, lh_extra = struct.unpack("<HH", data[local_offset + 26:local_offset + 30])
            comp_size = struct.unpack("<I", data[local_offset + 18:local_offset + 22])[0]
            end = local_offset + 30 + lh_name + lh_extra + comp_size
            last_entry_end = max(last_entry_end, end)
            spans.append((local_offset, end))
            pos += 46 + name_len + extra_len + comment_len_cd

        # 条目之间的空洞：正常件为 0（zipalign 的填充落在本地头 extra 里，不算空洞）
        inner_gap = 0
        spans.sort()
        for prev, cur in zip(spans, spans[1:]):
            if cur[0] > prev[1]:
                inner_gap += cur[0] - prev[1]

        # 条目未压缩形态：非 arsc 的大条目被整段 STORED（csize ≥ usize）
        uncompressed = []
        pos = cd_offset
        while pos + 46 <= len(data) and data[pos:pos + 4] == CD_SIG:
            (name_len, extra_len, comment_len_cd, _d) = struct.unpack(
                "<HHHH", data[pos + 28:pos + 36])
            csize, usize = struct.unpack("<II", data[pos + 20:pos + 28])
            name = data[pos + 46:pos + 46 + name_len].decode("utf-8", "replace")
            if name != ARSC_EXEMPT and usize >= UNCOMPRESSED_MIN and csize >= usize:
                uncompressed.append((name, usize))
            pos += 46 + name_len + extra_len + comment_len_cd
        uncompressed_bytes = sum(size for _, size in uncompressed)

        gap = cd_offset - last_entry_end
        signing = 0
        # APK Signing Block 结尾的 16 字节 magic 就在 cd_offset 之前
        if data[cd_offset - 16:cd_offset] == SIG_BLOCK_MAGIC:
            # 块大小在块头第二个 uint64（little endian），块尾还有一份
            size_at_tail = struct.unpack("<Q", data[cd_offset - 24:cd_offset - 16])[0]
            signing = size_at_tail + 8
        residual_before_cd = gap - signing

        problems = []
        if last_entry_end == 0:
            problems.append("中央目录解析不出任何条目（CD offset 或本地头损坏）")
        if residual_after_cd > LIMIT:
            problems.append("中央目录之后残留 %d B" % residual_after_cd)
        if residual_before_cd > LIMIT:
            problems.append("最后一个条目与中央目录之间残留 %d B" % residual_before_cd)
        if inner_gap > LIMIT:
            problems.append("条目之间有空洞 %d B" % inner_gap)
        if uncompressed:
            problems.append("未压缩大条目 %d 个共 %d B: %s" % (
                len(uncompressed), uncompressed_bytes,
                ", ".join("%s(%d B)" % (n, s) for n, s in uncompressed[:6])))
        state = "FAIL" if problems else "PASS"
        print("%s  %s  size=%d entries_end=%d cd=%d signblock=%d after_cd=%d before_cd=%d inner_gap=%d uncompressed_entries=%d/%d%s"
              % (state, path, len(data), last_entry_end, cd_offset, signing,
                 residual_after_cd, residual_before_cd, inner_gap,
                 len(uncompressed), uncompressed_bytes,
                 ("  ← " + "；".join(problems)) if problems else ""))
        if problems:
            bad = 1
    return bad


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
