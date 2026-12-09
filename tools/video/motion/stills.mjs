import {bundle} from '@remotion/bundler';
import {renderStill, selectComposition} from '@remotion/renderer';
import path from 'node:path';
const frames = process.argv.slice(3).map(Number);
const out = process.argv[2];
const serveUrl = await bundle({entryPoint: path.resolve('src/index.tsx')});
const composition = await selectComposition({serveUrl, id: 'Demo'});
for (const frame of frames) {
  await renderStill({serveUrl, composition, frame, output: path.join(out, `s${String(frame).padStart(5, '0')}.png`), scale: 0.5});
  console.log('frame', frame);
}
