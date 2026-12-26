import { createComponentVNode, createVNode } from 'inferno'
import RuleCell from 'dmn-js-decision-table/lib/features/decision-rules/components/DecisionRulesCellComponent'
import { Cell } from 'table-js/lib/components'

// Presentation provider only: preserve the rule's original expression and never install modeling.
export function createReadOnlyUserNames(isUserId, lookupName) {
  class UserCell extends RuleCell {
    componentDidMount() { this.resolveName() }
    componentDidUpdate() { this.resolveName() }
    componentWillUnmount() { this.live = false }
    identity() {
      if (this.props.cell.businessObject.$type !== 'dmn:LiteralExpression') return
      try {
        const id = JSON.parse(this.props.cell.businessObject.text || '')
        if (typeof id === 'string' && isUserId(id)) return id
      } catch { /* An expression is not a literal user selection. */ }
    }
    resolveName() {
      const id = this.identity()
      if (!id || id === this.resolvedId) return
      this.live = true
      this.resolvedId = id
      this.userName = undefined
      lookupName(id).then(name => {
        if (this.live && this.resolvedId === id) {
          this.userName = name || 'User name unavailable'
          this.forceUpdate()
        }
      })
    }
    render() {
      const id = this.identity()
      if (!id) return super.render()
      const { cell, row, col } = this.props
      return createComponentVNode(2, Cell, {
        className: 'output-cell directory-user-cell', elementId: cell.id,
        'data-row-id': row.id, 'data-col-id': col.id,
        children: createVNode(1, 'span', 'directory-user-name',
          this.resolvedId === id && this.userName || 'Loading user name…', 0, { title: id }),
      })
    }
  }
  function UserNames(components) {
    components.onGetComponent('cell', 2000, context => context.cellType === 'rule' ? UserCell : undefined)
  }
  UserNames.$inject = ['components']
  return { __init__: ['directoryUserNames'], directoryUserNames: ['type', UserNames] }
}
