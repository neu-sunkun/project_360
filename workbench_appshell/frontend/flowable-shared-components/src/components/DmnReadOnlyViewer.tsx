import { useEffect, useRef } from 'react'
import Viewer from 'dmn-js/lib/Viewer'
import { dmnUserModdle } from '../dmn/userSelection'
import { createReadOnlyUserNames } from '../dmn/readOnlyUserNames'
import { DirectoryUserNames, isEntraUserId, useDirectoryUserLookup } from './DirectoryUserName'
import 'dmn-js/dist/assets/dmn-js-shared.css'
import 'dmn-js/dist/assets/dmn-js-drd.css'
import 'dmn-js/dist/assets/dmn-js-decision-table.css'

interface Props {
  xml: string
  onError(message: string): void
}

export function DmnReadOnlyViewer({ xml, onError }: Props) {
  return <DirectoryUserNames><NamedViewer xml={xml} onError={onError} /></DirectoryUserNames>
}

function NamedViewer({ xml, onError }: Props) {
  const canvas = useRef<HTMLDivElement>(null)
  const lookup = useDirectoryUserLookup()!

  useEffect(() => {
    if (!canvas.current) return
    const instance = new Viewer({ container: canvas.current, moddleExtensions: { directory: dmnUserModdle },
      decisionTable: { additionalModules: [createReadOnlyUserNames(isEntraUserId, lookup)] },
    })
    instance.importXML(xml).catch((error: Error) => onError(`Could not open published DMN: ${error.message}`))
    return () => instance.destroy()
  }, [xml, onError, lookup])

  return <div className="dmn-canvas dmn-readonly-canvas" ref={canvas} aria-label="Published DMN decision table" />
}
