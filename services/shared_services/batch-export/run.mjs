import { spawn } from 'node:child_process';
import { createHash, randomUUID } from 'node:crypto';
import { once } from 'node:events';
import { createReadStream, createWriteStream } from 'node:fs';
import { copyFile, mkdir, mkdtemp, readFile, rename, rmdir, unlink, writeFile } from 'node:fs/promises';
import { dirname, join, resolve } from 'node:path';
import { createInterface } from 'node:readline';
import { finished } from 'node:stream/promises';
import { pathToFileURL } from 'node:url';

class BatchError extends Error {}

function requireValid(condition, message) {
  if (!condition) throw new BatchError(message);
}

function safeName(value) {
  return typeof value === 'string' && /^[A-Za-z0-9_][A-Za-z0-9_.-]*$/.test(value);
}

async function readJson(path, optional = false) {
  try {
    return JSON.parse(await readFile(path, 'utf8'));
  } catch (error) {
    if (optional && error.code === 'ENOENT') return null;
    throw error;
  }
}

export function validateDefinition(definition, date) {
  requireValid(safeName(definition.id) && safeName(definition.query), 'Invalid export definition');
  requireValid(Array.isArray(definition.files) && definition.files.length > 0, 'No output files defined');
  const filenames = new Set();
  const keys = new Set();
  return definition.files.map(file => {
    requireValid(typeof file.filename === 'string' && safeName(file.key) && !keys.has(file.key), 'Invalid output specification');
    const filename = file.filename.replaceAll('{YYYYMMDD}', date.replaceAll('-', ''));
    requireValid(safeName(filename) && !filenames.has(filename.toLowerCase()), 'Invalid or duplicate output filename');
    requireValid(Number.isInteger(file.columns) && file.columns > 0, 'Invalid column count');
    requireValid(file.headers === undefined || (Array.isArray(file.headers) && file.headers.length === file.columns &&
      file.headers.every(header => typeof header === 'string' && header.length > 0)), 'Invalid CSV headers');
    requireValid(['utf8', 'ascii', 'windows-1252'].includes(file.encoding), 'Unsupported encoding');
    const quoteColumns = file.quoteColumns ?? [];
    requireValid(Array.isArray(quoteColumns) && quoteColumns.every(index => Number.isInteger(index) && index >= 0 && index < file.columns), 'Invalid quoted column');
    keys.add(file.key);
    filenames.add(filename.toLowerCase());
    return { ...file, filename, quoteColumns: new Set(quoteColumns),
      keyPattern: file.uniqueAscendingKey ? new RegExp(file.uniqueAscendingKey) : null };
  });
}

const cp1252Special = new Map(Array.from('€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008dŽ\u008f\u0090‘’“”•–—˜™š›œ\u009džŸ',
  (character, index) => [character.codePointAt(0), index + 128]));

function encode(text, encoding) {
  if (encoding === 'utf8') return Buffer.from(text, 'utf8');
  const bytes = Buffer.allocUnsafe(text.length);
  for (let index = 0; index < text.length; index++) {
    const code = text.charCodeAt(index);
    const byte = code < 128 || (encoding === 'windows-1252' && code >= 160 && code <= 255)
      ? code : (encoding === 'windows-1252' ? cp1252Special.get(code) : undefined);
    requireValid(byte !== undefined, 'A field cannot be represented in the configured encoding');
    bytes[index] = byte;
  }
  return bytes;
}

function csvRecord(row, specification) {
  requireValid(row.length === specification.columns, 'Unexpected export column count');
  const fields = row.map((value, index) => {
    requireValid(value === null || ['string', 'number', 'boolean'].includes(typeof value), 'Unsupported export field type');
    const field = value === null ? '' : String(value);
    requireValid(!field.includes('\0'), 'An export field contains a NUL character');
    return specification.quoteColumns.has(index) || /[",\r\n]/.test(field) ? `"${field.replaceAll('"', '""')}"` : field;
  });
  return encode(fields.join(',') + '\r\n', specification.encoding);
}

function openReport(specification, directory) {
  const stream = createWriteStream(join(directory, specification.filename), { flags: 'wx', mode: 0o600 });
  const done = finished(stream);
  done.catch(() => {});
  return { specification, stream, done, hash: createHash('sha256'), rows: 0, bytes: 0, previousKey: null };
}

async function appendRecord(report, row) {
  const bytes = csvRecord(row, report.specification);
  report.hash.update(bytes);
  report.bytes += bytes.length;
  if (!report.stream.write(bytes)) await once(report.stream, 'drain');
}

async function appendRow(report, row) {
  if (report.specification.keyPattern) {
    const key = row[0];
    requireValid(typeof key === 'string' && report.specification.keyPattern.test(key), 'Invalid export account key');
    requireValid(report.previousKey === null || key > report.previousKey, 'Export keys must be unique and ascending');
    report.previousKey = key;
  }
  await appendRecord(report, row);
  report.rows++;
}

export async function prepareRecords(records, specifications, directory) {
  const received = [];
  let current;
  let snapshot;
  try {
    for await (const record of records) {
      if (Array.isArray(record)) {
        requireValid(current, 'Export row outside a file');
        await appendRow(current, record);
      } else if (record?.snapshot && !snapshot && !current && received.length === 0) {
        snapshot = record.snapshot;
      } else if (record?.start && snapshot && !current && record.start === specifications[received.length]?.key) {
        current = openReport(specifications[received.length], directory);
        if (current.specification.headers) await appendRecord(current, current.specification.headers);
      } else if (record?.end && current && record.end === current.specification.key) {
        current.stream.end();
        await current.done;
        received.push({ filename: current.specification.filename, rows: current.rows, bytes: current.bytes,
          sha256: current.hash.digest('hex') });
        current = null;
      } else {
        throw new BatchError('Unexpected export stream event');
      }
    }
    requireValid(snapshot && !current && received.length === specifications.length, 'The database export was incomplete');
    return { snapshot, files: received };
  } finally {
    if (current) {
      current.stream.destroy();
      await current.done.catch(() => {});
    }
  }
}

async function* commandRecords(command, query) {
  const process = spawn(command[0], command.slice(1), { windowsHide: true, stdio: ['pipe', 'pipe', 'ignore'] });
  const exit = new Promise((resolve, reject) => {
    process.once('error', reject);
    process.once('close', resolve);
  });
  exit.catch(() => {});
  process.stdin.on('error', () => {});
  process.stdin.end(query);
  try {
    for await (const line of createInterface({ input: process.stdout, crlfDelay: Infinity })) {
      let record;
      try { record = JSON.parse(line); } catch { throw new BatchError('Invalid export stream'); }
      yield record;
    }
    requireValid(await exit === 0, 'Database export query failed');
  } finally {
    if (process.exitCode === null && process.signalCode === null) process.kill();
  }
}

async function digestFile(path) {
  const hash = createHash('sha256');
  for await (const bytes of createReadStream(path)) hash.update(bytes);
  return hash.digest('hex');
}

async function existingDigest(path) {
  try {
    return await digestFile(path);
  } catch (error) {
    if (error.code === 'ENOENT') return null;
    throw error;
  }
}

async function removeFiles(directory, names) {
  await Promise.all(names.map(name => unlink(join(directory, name)).catch(() => {})));
}

async function prepareReceipt({ definition, date, root, run, output, command, query, specifications }) {
  const temporary = await mkdtemp(join(root, '.prepare-'));
  const manifest = 'prepared.json';
  try {
    const prepared = await prepareRecords(commandRecords(command, query), specifications, temporary);
    const receipt = { definition, date, output, ...prepared };
    await writeFile(join(temporary, manifest), JSON.stringify(receipt), { mode: 0o600 });
    try {
      await rename(temporary, run);
      return receipt;
    } catch (error) {
      const existing = await readJson(join(run, manifest), true);
      if (existing) return existing;
      throw error;
    }
  } finally {
    await removeFiles(temporary, [...specifications.map(file => file.filename), manifest]);
    await rmdir(temporary).catch(() => {});
  }
}

async function markPublished(run, name) {
  const marker = join(run, `published-${randomUUID()}.tmp`);
  try {
    await writeFile(marker, JSON.stringify({ publishedAt: new Date().toISOString() }), { mode: 0o600 });
    await rename(marker, join(run, name));
  } finally {
    await unlink(marker).catch(() => {});
  }
}

async function publish(run, output, receipt) {
  for (const [index, file] of receipt.files.entries()) {
    const marker = `published-${index}.json`;
    if (await readJson(join(run, marker), true)) continue;
    const destination = join(output, file.filename);
    if (await existingDigest(destination) !== file.sha256) {
      const temporary = join(output, `.batch-export-${randomUUID()}.tmp`);
      try {
        await copyFile(join(run, file.filename), temporary);
        requireValid(await digestFile(temporary) === file.sha256, 'An output file failed checksum validation');
        await rename(temporary, destination);
      } finally {
        await unlink(temporary).catch(() => {});
      }
    }
    await markPublished(run, marker);
  }
  await markPublished(run, 'published.json');
  await removeFiles(run, receipt.files.map(file => file.filename));
}

async function main(args) {
  const [definitionPath, date, destination, state, separator, ...command] = args;
  requireValid(definitionPath && /^\d{4}-\d{2}-\d{2}$/.test(date) && destination && state && separator === '--' && command.length,
    'Usage: node run.mjs DEFINITION YYYY-MM-DD OUTPUT STATE -- DATABASE_COMMAND [ARGS]');
  requireValid(!Number.isNaN(Date.parse(date)) && new Date(date).toISOString().slice(0, 10) === date, 'Invalid processing date');
  const definition = await readJson(definitionPath);
  const specifications = validateDefinition(definition, date);
  const output = resolve(destination);
  const root = resolve(state, definition.id);
  const run = join(root, date);
  await mkdir(root, { recursive: true });
  await mkdir(output, { recursive: true });

  const receipt = await readJson(join(run, 'prepared.json'), true) ?? await prepareReceipt({ definition: definition.id,
    date, root, run, output, command, query: await readFile(join(dirname(resolve(definitionPath)), definition.query), 'utf8'), specifications });
  requireValid(receipt.output === output && receipt.date === date && receipt.definition === definition.id &&
    receipt.files.length === specifications.length && receipt.files.every((file, index) => file.filename === specifications[index].filename),
  'Existing export receipt does not match this request');
  const alreadyPublished = await readJson(join(run, 'published.json'), true);
  if (!alreadyPublished) await publish(run, output, receipt);
  console.log(JSON.stringify({ status: alreadyPublished ? 'ALREADY_PUBLISHED' : 'PUBLISHED',
    definition: definition.id, date, snapshot: receipt.snapshot, files: receipt.files }));
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) main(process.argv.slice(2)).catch(error => {
  const reason = error instanceof BatchError ? error.message : (error.code ?? 'UNEXPECTED_ERROR');
  console.error(`Batch export failed: ${reason}`);
  process.exitCode = 1;
});
