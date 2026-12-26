// Extend dmn-js through its component providers and modeling commands, preserving undo/redo.
import { createVNode, createComponentVNode } from 'inferno'
import TypeMenu from 'dmn-js-decision-table/lib/features/type-ref/components/TypeRefCellContextMenu'
import RuleCell from 'dmn-js-decision-table/lib/features/decision-rules/components/DecisionRulesCellEditorComponent'
import OutputHeader from 'dmn-js-decision-table/lib/features/decision-table-head/editor/components/OutputCell'
import { Cell } from 'table-js/lib/components'

export const dmnUserModdle = {
  name: 'Directory', uri: 'https://uobkh.example/workflow-platform/dmn', prefix: 'directory',
  xml: { tagAlias: 'lowerCase' },
  types: [{ name: 'UserOutput', extends: ['dmn:OutputClause'],
    properties: [{ name: 'userSelection', isAttr: true, type: 'String' }] }],
}

export function createDmnUserModule(onSelect, lookupUser) {
  class UserTypeMenu extends TypeMenu {
    onTypeChange = (value) => {
      const output = this.props.context.output
      if (!output) {
        this._modeling.updateProperties(this.props.context.input, { inputExpression: { typeRef: value } })
        return
      }
      this._modeling.updateProperties(output, {
        typeRef: value === 'directory-user' ? 'string' : value,
        'directory:userSelection': value === 'directory-user' ? 'directory' : undefined,
      })
    }
    render() {
      const output = this.props.context.output
      if (!output) return super.render()
      const selected = output.get('directory:userSelection') === 'directory'
      return createVNode(1, 'div', 'type-ref-edit context-menu-container',
        createVNode(1, 'label', 'dms-form-control', [
          createVNode(1, 'span', 'dms-label', 'Type:'),
          createVNode(1, 'select', 'type-ref-edit-select', [
            ...this._dataTypes.getAll().map(type => createVNode(1, 'option', null, type, 0, { value: type })),
            createVNode(1, 'option', null, 'User (directory)', 0, { value: 'directory-user' }),
          ], 0, { 'aria-label': 'Output type', value: selected ? 'directory-user' : output.typeRef,
            onChange: event => this.onTypeChange(event.target.value) }),
          selected && createVNode(1, 'p', 'help', 'Select a user in each rule. Also map the matching Name and Email outputs in the workflow; approverUser provides approverName and approverEmail.'),
        ], 0), 0)
    }
  }
  class UserHeader extends OutputHeader {
    render() {
      const node = super.render()
      if (this.props.output.get('directory:userSelection') === 'directory') {
        const children = node.children
        children[children.length - 1] = createVNode(1, 'div', 'output-variable', 'User (directory)', 0, null, children[children.length - 1].key)
      }
      return node
    }
  }
  class UserCell extends RuleCell {
    componentWillMount() {
      super.componentWillMount()
      this._changeSupport.onElementsChanged(this.props.col.id, this.onElementsChanged)
    }
    componentDidMount() { this.resolveName() }
    componentDidUpdate() { this.resolveName() }
    resolveName() {
      if (this.props.col.businessObject.get('directory:userSelection') !== 'directory') return
      const text = this.props.cell.businessObject.text || ''
      if (text === this.resolvedText) return
      this.resolvedText = text
      this.userName = undefined
      this.live = true
      let id
      try { id = JSON.parse(text) } catch { return }
      if (typeof id !== 'string') return
      lookupUser(id).then(user => {
        if (this.live && this.resolvedText === text) { this.userName = user.name; this.forceUpdate() }
      }).catch(() => {})
    }
    componentWillUnmount() {
      this.live = false
      this._changeSupport.offElementsChanged(this.props.col.id, this.onElementsChanged)
      super.componentWillUnmount()
    }
    render() {
      const { cell, col, row, rowIndex, colIndex } = this.props
      if (col.businessObject.get('directory:userSelection') !== 'directory') return super.render()
      const text = cell.businessObject.text || ''
      const label = (this.resolvedText === text && this.userName) || (text && text.trim() !== 'null' ? text.replace(/^"|"$/g, '') : 'Select user')
      return createComponentVNode(2, Cell, {
        className: 'output-cell directory-user-cell', elementId: cell.id, coords: `${rowIndex}:${colIndex}`,
        'data-row-id': row.id, 'data-col-id': col.id,
        children: createVNode(1, 'button', 'dmn-user-button', label, 0, {
          type: 'button', 'aria-label': `Select user for ${col.businessObject.name || 'output'}, rule ${rowIndex + 1}`,
          onClick: event => { event.stopPropagation(); onSelect({
            entry: cell.businessObject, output: col.businessObject, modeling: this._modeling,
            rule: rowIndex + 1, trigger: event.currentTarget,
          }) },
        }),
      })
    }
  }
  function DirectoryComponents(components) {

    components.onGetComponent('cell', 2000, context => {
      if (context.cellType === 'rule') return UserCell
      if (context.cellType === 'output-header') return UserHeader
    })
  }
  DirectoryComponents.$inject = ['components']
  function DirectoryTypeProvider(components) {
    components.onGetComponent('context-menu', 750, context =>
      context?.contextMenuType === 'output-edit' ? UserTypeMenu : context?.contextMenuType === 'input-edit' ? TypeMenu : undefined)
  }
  DirectoryTypeProvider.$inject = ['components']
  return { __init__: ['directoryComponents'],
    directoryComponents: ['type', DirectoryComponents],
    typeRefEditingProvider: ['type', DirectoryTypeProvider] }
}
