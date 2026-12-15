// Publishes the appVersion of gradle.properties, built and signed on this PC: node tools/release.mjs "What is new"
// The files travel on a temporary branch; .github/workflows/publish.yml turns it into a release and deletes it.
import { execFileSync, execSync } from 'node:child_process';
import { readFileSync, rmSync } from 'node:fs';

const [notes, ...rest] = process.argv.slice(2);
if (!notes || rest.length) throw new Error('Usage: node tools/release.mjs "What is new"');
const version = readFileSync('gradle.properties', 'utf8').match(/^appVersion=(\d+\.\d{1,2}\.\d{1,2})\s*$/m)?.[1];
if (!version) throw new Error('appVersion in gradle.properties must look like 1.2.3');
const git = (args, env) => execFileSync('git', args, { encoding: 'utf8', env: { ...process.env, ...env } }).trim();

const repo = git(['remote', 'get-url', 'origin']).replace(/\.git$/, '');
if (git(['status', '--porcelain'])) throw new Error('Commit your changes first');
git(['fetch', 'origin', 'main']);
if (git(['rev-parse', 'HEAD']) !== git(['rev-parse', 'origin/main'])) throw new Error('Push main first');
if (git(['ls-remote', '--tags', 'origin', `v${version}`])) throw new Error(`v${version} already exists: raise appVersion in gradle.properties`);

const gradle = process.platform === 'win32' ? '.\\gradlew.bat' : './gradlew';
execSync(`${gradle} testDebugUnitTest assembleRelease --console=plain -PupdateUrl=${repo}/releases/latest/download/update.json`, { stdio: 'inherit' });
execFileSync(process.execPath, ['tools/update-manifest.mjs', `${repo}/releases/download/v${version}`, notes], { stdio: 'inherit' });

// A separate index leaves the working tree and the current branch alone.
const index = { GIT_INDEX_FILE: '.git/release-index' };
git(['read-tree', 'HEAD'], index);
git(['add', '-f', 'dist'], index);
const commit = git(['commit-tree', git(['write-tree'], index), '-p', 'HEAD', '-m', `Files of v${version}`]);
rmSync('.git/release-index');
git(['push', 'origin', `${commit}:refs/heads/publish/v${version}`]);
console.log(`Sent. The release appears in about a minute: ${repo}/releases`);
