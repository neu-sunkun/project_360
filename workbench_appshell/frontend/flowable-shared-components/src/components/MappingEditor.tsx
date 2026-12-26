import type { VariableMapping } from '../bpmn/mapping'

interface Props {
  title: string
  sourceLabel: string
  targetLabel: string
  mappings: VariableMapping[]
  onChange: (mappings: VariableMapping[]) => void
  readOnly?: boolean
}

export function MappingEditor({ title, sourceLabel, targetLabel, mappings, onChange, readOnly = false }: Props) {
  function update(index: number, field: keyof VariableMapping, value: string) {
    onChange(mappings.map((mapping, current) => (current === index ? { ...mapping, [field]: value } : mapping)))
  }

  return (
    <fieldset className="mapping-editor">
      <legend>{title}</legend>
      <div className="mapping-labels"><span>{sourceLabel}</span><span>{targetLabel}</span></div>
      {mappings.map((mapping, index) => (
        <div className="mapping-row" key={index}>
          <input aria-label={`${title} source ${index + 1}`} value={mapping.source} readOnly={readOnly} onChange={(e) => update(index, 'source', e.target.value)} />
          <span aria-hidden="true">→</span>
          <input aria-label={`${title} target ${index + 1}`} value={mapping.target} readOnly={readOnly} onChange={(e) => update(index, 'target', e.target.value)} />
          {!readOnly && <button type="button" className="icon-button" aria-label={`Remove ${title} mapping ${index + 1}`} onClick={() => onChange(mappings.filter((_, current) => current !== index))}>×</button>}
        </div>
      ))}
      {!readOnly && <button type="button" className="text-button" onClick={() => onChange([...mappings, { source: '', target: '' }])}>+ Add mapping</button>}
    </fieldset>
  )
}
