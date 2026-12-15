// Prepares a release for upload: node tools/update-manifest.mjs <https folder the files will be served from> [notes]
// Reads what Gradle built, so the announced version can never differ from the one inside the APK.
import { createHash } from 'node:crypto';
import { copyFileSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';

const [base, notes = ''] = process.argv.slice(2);
if (!base?.startsWith('https://')) throw new Error('First argument must be an https:// address');

const built = 'app/build/outputs/apk/release/';
const { versionCode, versionName, outputFile } = JSON.parse(readFileSync(built + 'output-metadata.json', 'utf8')).elements[0];
if (outputFile.includes('unsigned')) throw new Error('The APK is not signed: keystore.properties is missing');

const apk = readFileSync(built + outputFile);
const name = 'SaveGram.apk'; // always the same, so that releases/latest/download/SaveGram.apk keeps working
rmSync('dist', { recursive: true, force: true });
mkdirSync('dist');
copyFileSync(built + outputFile, `dist/${name}`);
writeFileSync('dist/update.json', JSON.stringify({
  versionCode,
  versionName,
  url: `${base.replace(/\/+$/, '')}/${name}`,
  sha256: createHash('sha256').update(apk).digest('hex'),
  size: apk.length,
  notes,
}, null, 2));
console.log(readFileSync('dist/update.json', 'utf8'));
