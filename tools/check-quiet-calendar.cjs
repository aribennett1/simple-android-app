// Run: TZ=America/New_York node tools/check-quiet-calendar.cjs
process.env.TZ = 'America/New_York';
require('../hebcal.js');
const assert = require('node:assert/strict');
const { HDate } = globalThis.HebcalLocal;
const calendar = require('../app/src/main/assets/quiet-calendar.json');
const holy = date => date.getDay() === 6 ||
  (date.getMonth() === 7 && [1,2,10,15,16,22,23].includes(date.getDate())) ||
  (date.getMonth() === 1 && [15,16,21,22].includes(date.getDate())) ||
  (date.getMonth() === 3 && [6,7].includes(date.getDate()));
const quiet = time => calendar.intervals.some(([start,end]) => start <= time && time < end);
let days = 0;
for (let date = new Date(2025,0,1,12); date.getFullYear() <= 2100; date.setDate(date.getDate()+1)) {
  assert.equal(quiet(+date), holy(new HDate(date)), `${date}: ${new HDate(date)}`);
  days++;
}
for (const [start,end] of calendar.intervals) {
  assert(start < end);
  assert(!quiet(start - 1));
  assert(quiet(start));
  assert(quiet(end - 1));
  assert(!quiet(end));
}
// New York local clocks across winter, summer, and multi-day holidays.
const display = time => new Date(time).toLocaleString('en-US', {timeZone:'America/New_York'});
const upcoming = calendar.intervals.find(([start]) => start >= Date.parse('2026-12-10T00:00:00Z'));
assert.equal(upcoming[0], Date.parse('2026-12-11T16:25:00-05:00'));
assert.equal(upcoming[1], Date.parse('2026-12-12T17:29:00-05:00'));
console.log(`Passed ${days} Hebrew-date checks and ${calendar.intervals.length} interval boundary checks.`);
console.log('Example:', upcoming.map(display));
