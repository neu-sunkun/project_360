export function ExternalTaskNotice({ externalApplication }: Readonly<{ externalApplication?: string | null }>) {
  return externalApplication ? <p className="help">Handled in {externalApplication}</p> : null
}
