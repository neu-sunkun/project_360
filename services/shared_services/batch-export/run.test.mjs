import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { mkdir, mkdtemp, readFile, readdir, rm, rmdir, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';
import test from 'node:test';

const run = promisify(execFile);
const runner = fileURLToPath(new URL('./run.mjs', import.meta.url));
const date = '2026-12-01';
const records = [
  { snapshot: { run: 1 } }, { start: 'detail' }, ['0000123', 'text, "quoted" €'], { end: 'detail' },
  { start: 'keys' }, ['0000123'], ['0000456'], { end: 'keys' },
];

async function fixture(t, headers) {
  const parent = resolve(tmpdir());
  const root = await mkdtemp(join(parent, 'workbench-batch-export-'));
  t.after(async () => {
    assert.equal(dirname(resolve(root)), parent);
    await rm(root, { force: true, recursive: true });
  });
  const output = join(root, 'outbound');
  const state = join(root, 'state');
  const definition = join(root, 'definition.json');
  await mkdir(output);
  await writeFile(join(root, 'fixture.sql'), 'fixture');
  await writeFile(definition, JSON.stringify({ id: 'fixture', query: 'fixture.sql', files: [
    { key: 'detail', filename: 'detail.csv', columns: 2, encoding: 'windows-1252', quoteColumns: [0], headers },
    { key: 'keys', filename: 'keys_{YYYYMMDD}', columns: 1, encoding: 'ascii', uniqueAscendingKey: '^[0-9]{7}$' },
  ] }));
  const invoke = source => run(process.execPath, [runner, definition, date, output, state, '--', process.execPath, '-e', source]);
  return { output, invoke };
}

function source(rows) {
  return `for (const row of ${JSON.stringify(rows)}) console.log(JSON.stringify(row))`;
}

test('a malformed second file leaves both final paths unpublished', async t => {
  const { invoke, output } = await fixture(t);
  await assert.rejects(invoke(source([...records.slice(0, 6), ['0000123'], records.at(-1)])),
    /unique and ascending/);
  assert.deepEqual(await readdir(output), []);
});

test('retry retains the prepared snapshot and resumes after the first delivered file', async t => {
  const { invoke, output } = await fixture(t);
  const keys = join(output, 'keys_20261201');
  const detail = join(output, 'detail.csv');
  await mkdir(keys);
  await assert.rejects(invoke(source(records)), /Batch export failed/);
  assert.deepEqual(await readFile(detail), Buffer.concat([
    Buffer.from('"0000123","text, ""quoted"" ', 'ascii'), Buffer.from([0x80]), Buffer.from('"\r\n', 'ascii'),
  ]));
  await rmdir(keys);
  assert.equal(JSON.parse((await invoke('process.exit(21)')).stdout).status, 'PUBLISHED');
  assert.equal(await readFile(keys, 'ascii'), '0000123\r\n0000456\r\n');
  assert.equal(JSON.parse((await invoke('process.exit(21)')).stdout).status, 'ALREADY_PUBLISHED');
});

test('optional headers are delivered without increasing the row count', async t => {
  const { output, invoke } = await fixture(t, ['Account', 'Detail']);
  const result = JSON.parse((await invoke(source(records))).stdout);
  assert.equal(result.files[0].rows, 1);
  const file = await readFile(join(output, 'detail.csv'));
  assert.equal(file.subarray(0, 18).toString('ascii'), '"Account",Detail\r\n');
  assert.equal(file.length, result.files[0].bytes);
  assert.equal(await readFile(join(output, 'keys_20261201'), 'ascii'), '0000123\r\n0000456\r\n');
});
