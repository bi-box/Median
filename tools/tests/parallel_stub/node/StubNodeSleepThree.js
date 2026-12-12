'use strict';
// 并行自证桩（r10/W10-S），见 StubNodeSleepTwo.js 的说明。
const fs = require('node:fs');
const startMs = Date.now();
const base = process.env.TMP ? process.env.TMP.split('/').pop() : '';
const spanLog = process.env.STATIC_CHECKS_STUB_SPAN_LOG || '';
setTimeout(() => {
  const endMs = Date.now();
  const tmpNote = base ? ' STUB-TMP ' + base : '';
  console.log('STUB-RAN StubNodeSleepThree' + tmpNote + ' STUB-SPAN ' + startMs + ':' + endMs);
  if (spanLog) fs.appendFileSync(spanLog, 'StubNodeSleepThree ' + startMs + ' ' + endMs + '\n');
}, 1000);
