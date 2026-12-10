// Offline generator; uses the user's existing bundled @hebcal/core 5.9.8.
// Run: node tools/generate-quiet-calendar.cjs
const fs = require('node:fs');
const path = require('node:path');
require('../hebcal.js');
const { HebrewCalendar, Location } = globalThis.HebcalLocal;
const location = new Location(39.366522, -76.669726, false,
  'America/New_York', 'Baltimore, MD 21209', 'US');
const firstYear = 2025;
const lastYear = 2100;
const events = [];
for (let year = firstYear - 1; year <= lastYear + 1; year++) {
  events.push(...HebrewCalendar.calendar({year, location, candlelighting: true,
    candleLightingMins: 18, havdalahMins: 45, il: false})
    .filter(event => event.eventTime &&
      ['Candle lighting', 'Havdalah'].includes(event.getDesc())));
}
events.sort((a, b) => a.eventTime - b.eventTime);
const intervals = [];
let start = null;
for (const event of events) {
  const time = event.eventTime.getTime();
  if (event.getDesc() === 'Candle lighting') {
    if (start === null) start = time;
  } else if (start !== null) {
    intervals.push([start, time]);
    start = null;
  }
}
const calendar = {
  source: 'Hebcal @hebcal/core 5.9.8 (bundled hebcal.js)',
  location: { zip: '21209', latitude: 39.366522, longitude: -76.669726,
    timeZone: 'America/New_York', diaspora: true },
  candleLightingMinutesBeforeSunset: 18,
  endMinutesAfterSunset: 45,
  validFrom: Date.parse(`${firstYear}-01-01T00:00:00-05:00`),
  validUntil: Date.parse(`${lastYear + 1}-01-01T00:00:00-05:00`),
  intervals
};
const dest = path.join(__dirname, '../app/src/main/assets/quiet-calendar.json');
fs.writeFileSync(dest, JSON.stringify(calendar));
console.log(`Wrote ${intervals.length} intervals to ${dest}`);
