import { readdir, readFile, writeFile, rename } from 'node:fs/promises'
import { createHash } from 'node:crypto'
const output = new URL('../dist/', import.meta.url)
const files = await readdir(output)
const entry = files.find(file => /^mount\..+\.js$/.test(file))
if (!entry) throw new Error('Missing mount bundle')
const integrity = bytes => 'sha384-' + createHash('sha384').update(bytes).digest('base64')
const styles = []
for (const file of files.filter(file => file.endsWith('.css'))) {
  const bytes = await readFile(new URL(file, output))
  const name = 'styles.' + createHash('sha256').update(bytes).digest('hex').slice(0, 16) + '.css'
  await rename(new URL(file, output), new URL(name, output))
  styles.push({ file: name, integrity: integrity(bytes) })
}
await writeFile(new URL('manifest.json', output), JSON.stringify({
  version: new Date().toISOString(), contractVersion:1, moduleKey:'cases', basePath:'/workflow/cases', entry,
  integrity: integrity(await readFile(new URL(entry, output))), styles,
}, null, 2))
