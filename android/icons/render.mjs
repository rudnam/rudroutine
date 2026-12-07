// Draws every raster icon from web/public/icon.svg, so the web app, the Play Store
// listing and the Android app all show the same icon. Run it with android/icons.sh
// (it needs a browser, so it runs in Docker).
import { readFileSync, writeFileSync } from 'node:fs';
import { chromium } from 'playwright';

const root = process.argv[2];
const square = readFileSync(`${root}/web/public/icon.svg`, 'utf8'); // full bleed: platforms mask it
const res = `${root}/android/app/src/main/res`;
// Android 8+'s adaptive icon: the foreground without its tile, on the 108dp canvas with the
// tile's 512 units in the middle 72dp (the part every launcher mask shows). The tile's
// colour is drawable/ic_launcher_gradient.
const foreground = square
  .replace(/<rect id="tile"[^>]*\/>/, '')
  .replace('viewBox="0 0 512 512"', 'viewBox="-128 -128 768 768"');
// Android 13's themed icon: the same foreground, which the launcher tints with one colour,
// keeping only how opaque each pixel is. Strip the drop shadow and flatten colours to solid
// alpha-preserving silhouettes so the pills and checkmark read crisply at any tint.
const monochrome = foreground
  .replace(/ filter="url\(#pebble-shadow\)"/g, '')
  .replace(/^<svg([^>]*)>/, '<svg$1><defs><filter id="mono" color-interpolation-filters="sRGB" x="-20%" y="-20%" width="140%" height="140%">'
    + '<feColorMatrix values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 1 0"/></filter></defs><g filter="url(#mono)">')
  .replace(/<\/svg>\s*$/, '</g></svg>');
const densities = { mdpi: 1, hdpi: 1.5, xhdpi: 2, xxhdpi: 3, xxxhdpi: 4 };

// [file, svg, canvas px]
const jobs = [
  [`${root}/web/public/icon-192.png`, square, 192],
  [`${root}/web/public/icon-512.png`, square, 512],
  [`${root}/android/store_icon.png`, square, 512],
  // The sign-in screen's 72dp logo, at xxxhdpi.
  [`${root}/android/core/designsystem/src/main/res/drawable-nodpi/core_designsystem_logo.png`, square, 288],
];
for (const [d, x] of Object.entries(densities)) {
  jobs.push([`${res}/mipmap-${d}/ic_launcher_foreground.png`, foreground, 108 * x]);
  jobs.push([`${res}/mipmap-${d}/ic_launcher_monochrome.png`, monochrome, 108 * x]);
}

const browser = await chromium.launch();
const page = await browser.newPage();
for (const [file, svg, size] of jobs) {
  await page.setViewportSize({ width: size, height: size });
  await page.setContent(`<style>html,body{margin:0;background:transparent}</style>
<img width="${size}" height="${size}" style="display:block" src="data:image/svg+xml;base64,${Buffer.from(svg).toString('base64')}">`);
  await page.locator('img').evaluate((img) => img.decode());
  writeFileSync(file, await page.screenshot({ omitBackground: true }));
  console.log(`${file.slice(root.length + 1)} ${size}px`);
}
await browser.close();
