import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import postcss from 'postcss';
import {JSDOM} from 'jsdom';
import {flowableStyles} from '../flowable.styles.mjs';

test('production CSS scoping preserves the workflow root flex and parent height', async () => {
  const paths = ['../flowable/workflow-platform/src/integration.css', '../flowable-shared-components/src/responsive.css'];
  const output = [];
  for (const path of paths) {
    const url = new URL(path, import.meta.url);
    output.push((await postcss([flowableStyles()]).process(await readFile(url, 'utf8'), {from:fileURLToPath(url)})).css);
  }
  const dom = new JSDOM('<div id="host"><div class="workflow-platform-root workflow-local-surface workflow-platform-embedded" style="--workspace-height:394px"><main class="page"></main></div></div>');
  try {
    const style = dom.window.document.createElement('style');
    style.textContent = output.join('\n');
    dom.window.document.head.append(style);
    const surface = dom.window.document.querySelector('.workflow-local-surface');
    const computed = dom.window.getComputedStyle(surface);
    assert.equal(computed.flexGrow, '1', 'Root must grow again after a smaller viewport');
    assert.equal(computed.height, '100%', 'Later responsive CSS must not size root from its own saved height');
    assert.equal(computed.minHeight, '0px');
    assert.equal(computed.minWidth, '0px');
    assert.equal(computed.overflow, 'hidden');
    assert.match(computed.container, /workbench-ui/);
  } finally { dom.window.close(); }
});
