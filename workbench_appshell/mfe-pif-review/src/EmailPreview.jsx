import React, { useMemo } from "react";
import { emailPreviewDocument } from "./emailPreviewDocument";

const plain = { margin: 0, padding: 10, background: "#f6f8fa", border: "1px solid #e6ebf1",
  borderRadius: 6, whiteSpace: "pre-wrap", overflowWrap: "anywhere", fontSize: 12, maxHeight: 360, overflow: "auto" };

export default function EmailPreview({ htmlBody, textBody, index }) {
  const document = useMemo(() => emailPreviewDocument(htmlBody), [htmlBody]);
  const text = textBody || "(no plain-text body)";
  return document
    ? <iframe title={`HTML email preview ${index + 1}`} sandbox="" referrerPolicy="no-referrer" srcDoc={document}
        style={{ width: "100%", minHeight: 220, border: "1px solid #d9e0e8", borderRadius: 5 }} />
    : <pre style={plain}>{text}</pre>;
}
