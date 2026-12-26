// Expose the existing rule context menu through a native row-number button.
import { createVNode } from 'inferno'
import IndexCell from 'dmn-js-decision-table/lib/features/decision-rule-indices/components/DecisionRuleIndexCellComponent'
import { inject } from 'table-js/lib/components'

class RuleIndexActions extends IndexCell {
  constructor(props, context) { super(props, context); inject(this) }
  render() {
    const node = super.render()
    const { row, rowIndex } = this.props
    const indexKey = node.children[node.children.length - 1].key
    node.children[node.children.length - 1] = createVNode(1, 'button', 'dmn-rule-actions', [
      String(rowIndex + 1),
      createVNode(1, 'span', null, ' ▾', 0, { 'aria-hidden': 'true' }),
    ], 0, {
      type: 'button', 'aria-label': `Row ${rowIndex + 1} actions`,
      'aria-haspopup': 'menu', title: 'Open row actions',
      // Let the button activate normally without Enter adding another rule.
      onkeydown: event => {
        if (event.key === 'Enter' || event.key === ' ') event.stopPropagation()
      },
      onClick: event => {
        event.stopPropagation()
        const bounds = event.currentTarget.getBoundingClientRect()
        this.contextMenu.open({ x: bounds.left, y: bounds.bottom }, {
          contextMenuType: 'context-menu', id: row.id,
        })
      },
    }, indexKey)
    return node
  }
}
RuleIndexActions.$inject = ['contextMenu']

function RuleRowActions(components) {
  components.onGetComponent('cell', 2000, context =>
    context.cellType === 'before-rule-cells' ? RuleIndexActions : undefined)
}
RuleRowActions.$inject = ['components']
export const ruleRowActions = {

  decisionRuleIndices: ['type', RuleRowActions],
}
