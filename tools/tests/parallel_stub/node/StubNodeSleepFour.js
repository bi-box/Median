'use strict';
// 并行自证桩（r10/W10-S），见 StubNodeSleepTwo.js 的说明。
//
// 它是「失败聚合」那条腿的载体：设了 STATIC_CHECKS_SELFTEST_STUB_FAIL=1 就在打印 STUB-RAN 之后退出 1，
// 于是自证脚本能断言「整体非 0，但另外 3 个桩照样跑完、失败行逐条可见」。
const fs = require('node:fs');
const startMs = Date.now();
const base = process.env.TMP ? process.env.TMP.split('/').pop() : '';
const spanLog = process.env.STATIC_CHECKS_STUB_SPAN_LOG || '';
setTimeout(() => {
  const endMs = Date.now();
  const tmpNote = base ? ' STUB-TMP ' + base : '';
  console.log('STUB-RAN StubNodeSleepFour' + tmpNote + ' STUB-SPAN ' + startMs + ':' + endMs);
  if (spanLog) fs.appendFileSync(spanLog, 'StubNodeSleepFour ' + startMs + ' ' + endMs + '\n');
  if (process.env.STATIC_CHECKS_SELFTEST_STUB_FAIL === '1') {
    console.log('STUB-FAIL StubNodeSleepFour（注入失败：验证失败逐条聚合）');
    process.exit(1);
  }
}, 1000);
