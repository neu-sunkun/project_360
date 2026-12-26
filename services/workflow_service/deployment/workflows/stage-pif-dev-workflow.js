// Review the current published version, then run this in the dev Workbench console as a Workflow Editor.
// It saves a personal draft for validation and submission in Workbench.
(async () => {
  const devOrigin = "https://360-dev-workbench-nlb-08be6093f26a6a62.elb.ap-southeast-1.amazonaws.com";
  if (location.origin !== devOrigin) throw new Error("Open the EKS dev Workbench before running this script.");

  const definitionId = "a9ad90da-9097-4ca4-bc0b-9e1050f95bde";
  const expectedKey = "pif_workflow_a9ad90da90974ca4bc0b9e1050f95bde";
  const [handle] = await showOpenFilePicker();
  const file = await handle.getFile();
  const content = await file.text();
  const xml = new DOMParser().parseFromString(content, "application/xml");
  const process = xml.getElementsByTagNameNS("http://www.omg.org/spec/BPMN/20100524/MODEL", "process")[0];
  if (file.name !== "pif-dev.bpmn" || process?.id !== expectedKey) {
    throw new Error("Select the reviewed pif-dev.bpmn file.");
  }
  const reviewedVersion = prompt("Enter the published PIF workflow version you reviewed.")?.trim();
  if (reviewedVersion === undefined) return;
  const expectedPublishedVersion = Number(reviewedVersion);
  if (!/^[1-9]\d*$/.test(reviewedVersion) || !Number.isSafeInteger(expectedPublishedVersion)) {
    throw new Error("Enter a positive published version number.");
  }

  const session = await fetch("/api/auth/session");
  const csrf = session.headers.get("x-csrf-token");
  const sessionId = session.headers.get("x-session-id");
  if (!session.ok || !csrf || !sessionId) throw new Error("Sign in to dev Workbench first.");

  async function call(path, method = "GET", body) {
    const response = await fetch("/api/services/workflow-platform/api/v1" + path, {
      method,
      headers: { "Content-Type": "application/json", "X-CSRF-Token": csrf, "X-Session-Id": sessionId },
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    if (!response.ok) throw new Error(`${response.status} ${await response.text()}`);
    return response.json();
  }

  const { definition } = await call(`/workflow-definitions/${definitionId}`);
  if (definition.key !== expectedKey || definition.latestPublishedVersion !== expectedPublishedVersion) {
    throw new Error("The published workflow has changed. Review the new version before staging this revision.");
  }

  const path = `/authoring/WORKFLOW/${definitionId}/mine`;
  const snapshot = await call(path);
  if (snapshot.latestPublishedVersion !== expectedPublishedVersion) {
    throw new Error("The published workflow has changed. Review the new version before staging this revision.");
  }
  if (snapshot.draft && snapshot.draft.baseVersion !== expectedPublishedVersion) {
    throw new Error("Your personal draft is based on a different published version. Review it before staging this revision.");
  }
  if (snapshot.draft?.content.trim() !== content.trim()) {
    if (snapshot.draft) {
      const published = await call(`/workflow-definitions/${definitionId}/versions/${expectedPublishedVersion}`);
      if (snapshot.draft.state !== "DRAFT" || snapshot.draft.content.trim() !== published.bpmnXml.trim()) {
        throw new Error("You already have a personal draft. Review it before staging this revision.");
      }
    }
    const opened = await call(path + "/open", "POST");
    const { draft } = opened;
    if (opened.latestPublishedVersion !== expectedPublishedVersion || draft.baseVersion !== expectedPublishedVersion) {
      throw new Error("The published workflow has changed. Review the new version before staging this revision.");
    }
    if (draft.revision !== (snapshot.draft?.revision ?? 1) || (snapshot.draft && draft.id !== snapshot.draft.id)) {
      throw new Error("The personal draft changed. Review it before staging again.");
    }
    await call(path, "PUT", { content, revision: draft.revision });
  }
  location.assign(`/workflow/workflows/${definitionId}/edit`);
})();
