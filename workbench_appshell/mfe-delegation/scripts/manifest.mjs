import { readdir, readFile, writeFile, rename } from 'node:fs/promises'
import { createHash } from 'node:crypto'
const output = new URL('../dist/', import.meta.url)
const { version } = JSON.parse(await readFile(new URL('../package.json', import.meta.url), 'utf8'))
const files = await readdir(output)
const entry = files.find(file => /^mount\.[\w-]+\.js$/.test(file))
if (!entry) throw new Error('Delegation build entry is missing')
const integrity = bytes => 'sha384-' + createHash('sha384').update(bytes).digest('base64')
const styles = []
for (const css of files.filter(file => file.endsWith('.css'))) {
  const content = await readFile(new URL(css, output))
  const name = 'styles.' + createHash('sha256').update(content).digest('hex').slice(0, 16) + '.css'
  await rename(new URL(css, output), new URL(name, output))
  styles.push({ file: name, integrity: integrity(content) })
}
await writeFile(new URL('manifest.json', output), JSON.stringify({ contractVersion: 1, moduleKey: 'delegation', basePath: '/my/availability',
  version, entry, integrity: integrity(await readFile(new URL(entry, output))), styles }, null, 2))
console.log('Built independent delegation manifest and integrity hashes')
