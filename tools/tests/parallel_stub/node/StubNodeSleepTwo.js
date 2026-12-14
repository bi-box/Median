'use strict';
// 并行自证桩（r10/W10-S）。
//
// 只给 tools/tests/static_checks_parallel_selftest.sh 的「node 夹具」路径用：它把 STATIC_CHECKS_NODE_STUB_DIR
// 指到本目录，于是 tools/static_checks.sh 的 node 批次被换成这几个桩，走的仍是生产那条
// run_fixed_jobs → schedule_jobs（同一份调度器：独立 mktemp -d、失败逐条聚合、MAX_JOBS 可覆盖）。
//
// 为什么放在 parallel_stub/node/ 而不是 tools/tests/ 下：`tools/tests/*.js` 是默认门禁的夹具面，
// 自证桩不许混进去（改名/挪位会静默扩大默认门禁的覆盖面）。
//
// 两个自证信号（用字符串拼接而不是嵌套模板，免得自证桩自己先出语法问题）：
//   STUB-TMP  = 调度器给本作业注入的独立临时目录名（自动发现路径只回显最后一行且截到 100 字符，所以只打目录名）；
//   STUB-SPAN = 本进程 [开始毫秒, 结束毫秒]；同时追加到 $STATIC_CHECKS_STUB_SPAN_LOG，供自证脚本判「区间相交」。
const fs = require('node:fs');
const startMs = Date.now();
const base = process.env.TMP ? process.env.TMP.split('/').pop() : '';
const spanLog = process.env.STATIC_CHECKS_STUB_SPAN_LOG || '';
setTimeout(() => {
  const endMs = Date.now();
  const tmpNote = base ? ' STUB-TMP ' + base : '';
  console.log('STUB-RAN StubNodeSleepTwo' + tmpNote + ' STUB-SPAN ' + startMs + ':' + endMs);
  if (spanLog) fs.appendFileSync(spanLog, 'StubNodeSleepTwo ' + startMs + ' ' + endMs + '\n');
}, 1000);
