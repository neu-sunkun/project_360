import selectorParser from 'postcss-selector-parser';
// Scope Workflow and engine CSS in normal DOM; retain existing remote isolation.
export function flowableStyles() {
  return {
    postcssPlugin: 'workbench-workflow-source-styles',
    Rule(rule) {
      const file = (rule.source?.input.file || '').replaceAll('\\', '/');
      if (!(file.includes('/workflow-platform/') || file.includes('/flowable-shared-components/')) && !/node_modules\/(?:bpmn-js|diagram-js|dmn-js[^/]*|table-js)\//.test(file)) return;
      if (rule.parent?.type === 'atrule' && /keyframes$/.test(rule.parent.name)) return;
      rule.selector = selectorParser(selectors => {
        selectors.each(selector => {
          if (selector.nodes.some(node => node.type === 'class' && node.value === 'workflow-platform-root')) return;
          if (selector.first?.type !== 'class' || selector.first.value !== 'workflow-platform-embedded') selector.prepend(selectorParser.combinator({value:' '}));
          selector.prepend(selectorParser.className({value:'workflow-platform-root'}));
        });
      }).processSync(rule.selector);
    },
    AtRule: { media(rule) {
      const file = (rule.source?.input.file || '').replaceAll('\\', '/');
      if (((file.includes('/workflow-platform/') || file.includes('/flowable-shared-components/')) || file.includes('/email-template-editor/')) && /^\((?:min|max)-width:\s*\d+px\)$/.test(rule.params)) {
        rule.name = 'container'; rule.params = 'workbench-ui ' + rule.params;
      }
    } },
  };
}
