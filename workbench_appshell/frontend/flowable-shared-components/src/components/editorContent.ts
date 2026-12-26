/** Coalesce command events and discard stale exports or exports from destroyed editors. */
export function observeEditorContent(save: () => Promise<string>, report: (xml: string | null) => void, onError: (message: string) => void) {
  let active = true
  let revision = 0
  let timer: ReturnType<typeof setTimeout> | undefined
  return {
    changed() {
      if (!active) return
      const current = ++revision
      report(null)
      clearTimeout(timer)
      timer = setTimeout(() => {
        void save().then(xml => { if (active && current === revision) report(xml) })
          .catch((error: Error) => { if (active && current === revision) onError(`Could not check editor changes: ${error.message}`) })
      }, 0)
    },
    destroy() { active = false;revision++;clearTimeout(timer) },
  }
}
