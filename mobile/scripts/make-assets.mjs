// Draws the starter app icon and splash screens into assets/ (brand colours, scissors mark).
// Replace the PNGs with a designer's artwork any time, then run `npm run assets`.
import { mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import sharp from "sharp";

const out = join(dirname(fileURLToPath(import.meta.url)), "..", "assets");
mkdirSync(out, { recursive: true });

const CREME = "#EEE4DA", SAND = "#D8C4AC", BURGUNDY = "#4D0E13";

// Scissors on a 1024 grid, scaled around the centre.
const scissors = (color, accent, scale = 1) => `
  <g transform="translate(512 512) scale(${scale}) translate(-512 -512)"
     fill="none" stroke="${color}" stroke-linecap="round">
    <line x1="455" y1="615" x2="655" y2="250" stroke-width="46"/>
    <line x1="569" y1="615" x2="369" y2="250" stroke-width="46"/>
    <circle cx="400" cy="704" r="84" stroke-width="36"/>
    <circle cx="624" cy="704" r="84" stroke-width="36"/>
    <circle cx="512" cy="512" r="20" fill="${accent}" stroke="none"/>
  </g>`;

const svg = (size, body, bg) => Buffer.from(
  `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 1024 1024">
     ${bg ? `<rect width="1024" height="1024" fill="${bg}"/>` : ""}${body}</svg>`);

const write = (name, size, body, bg) => sharp(svg(size, body, bg)).png().toFile(join(out, name));

await Promise.all([
  write("icon-only.png", 1024, scissors(CREME, SAND, 0.9), BURGUNDY),
  // Android adaptive icon: the foreground must sit inside the middle 66%.
  write("icon-foreground.png", 1024, scissors(CREME, SAND, 0.6)),
  write("icon-background.png", 1024, "", BURGUNDY),
  write("splash.png", 2732, scissors(BURGUNDY, "#C8A49F", 0.35), CREME),
  write("splash-dark.png", 2732, scissors(CREME, SAND, 0.35), BURGUNDY),
]);
console.log(`Icon and splash images written to ${out}`);
