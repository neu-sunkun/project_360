// Native label inputs avoid contenteditable selection restoration across Shadow DOM.
// Keep dmn-js persistence, debounce, expression editing and undo/redo unchanged.
import { createComponentVNode } from 'inferno'
import Input from 'dmn-js-shared/lib/components/Input'
import InputEditor from 'dmn-js-decision-table/lib/features/decision-table-head/editor/components/InputEditor'
import OutputEditor from 'dmn-js-decision-table/lib/features/decision-table-head/editor/components/OutputEditor'
import InputMenu from 'dmn-js-decision-table/lib/features/decision-table-head/editor/components/InputCellContextMenu'
import OutputMenu from 'dmn-js-decision-table/lib/features/decision-table-head/editor/components/OutputCellContextMenu'
import InputProvider from 'dmn-js-decision-table/lib/features/decision-table-head/editor/InputEditingProvider'
import OutputProvider from 'dmn-js-decision-table/lib/features/decision-table-head/editor/OutputEditingProvider'

class NativeInputEditor extends InputEditor {
  render() {
    const node = super.render()
    node.children[0].children = createComponentVNode(2, Input, {
      label: this.translate('Input label'), className: 'dms-input-label',
      value: this.props.label || '', placeholder: this.translate('Input'),
      onInput: this.handleLabelChange,
    })
    return node
  }
}
class NativeOutputEditor extends OutputEditor {
  render() {
    const node = super.render()
    node.children[0].children = createComponentVNode(2, Input, {
      label: this.translate('Output label'), className: 'dms-output-label',
      value: this.props.label || '', placeholder: this.translate('Output'),
      onInput: this.setLabel,
    })
    return node
  }
}
class NativeInputMenu extends InputMenu {
  render() { const node = super.render(); node.type = NativeInputEditor; return node }
}
class NativeOutputMenu extends OutputMenu {
  render() { const node = super.render(); node.type = NativeOutputEditor; return node }
}
// Substitute only the label menus registered by the original providers.
function labelComponents(components) {
  return {
    onGetComponent(...args) {
      const callback = args.pop()
      components.onGetComponent(...args, context => {
        const component = callback(context)
        return component === InputMenu ? NativeInputMenu : component === OutputMenu ? NativeOutputMenu : component
      })
    },
  }
}
class NativeInputProvider extends InputProvider {
  constructor(components, ...services) { super(labelComponents(components), ...services) }
}
class NativeOutputProvider extends OutputProvider {
  constructor(components, ...services) { super(labelComponents(components), ...services) }
}
export const nativeHeaderEditing = {
  inputEditingProvider: ['type', NativeInputProvider],
  outputEditingProvider: ['type', NativeOutputProvider],
}
