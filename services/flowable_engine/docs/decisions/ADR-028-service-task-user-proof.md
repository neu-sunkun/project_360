# ADR-028 Service task user proof

Workflow Service uses Gateway registration as the service list for task operations. A service JWT must target workflow-service and carry workflow.task.complete.service. Task access is limited to the service recorded on the case. Running cases that started before origin was recorded retain BPMN app:delegatedService ownership. This removes the second service list and WORKFLOW_TASK_DELEGATION_GRANTS. Shared-key mode refuses service task operations. The case owner still needs a valid proof of user action, and only reviewed Gateway routes can produce a proof. A newly registered service cannot complete a task with its registration alone.

The Gateway signs a short-lived user proof (token B) for approved routes. The owning service sends it to authorize before saving a decision. Workflow Service verifies the proof, checks task eligibility, and records the proof ID and authorization in one transaction. An authorized command can be delivered after proof expiry. Audit stores the service, verified actor and proof ID.

Case API supplies the authoritative external reference over its authenticated internal endpoint. The signed path must contain that reference as a whole segment. The same command can retry authorization with the same still-valid proof. A different command must use an unused proof.

Case API stores the verified creating service and its required application name. It sets protected workflow variables caseSource and caseApplication. Workflow Service stores origin with the durable start identity and resolves child tasks through the root case. Cases refuses task writes for external cases. Admin and superadmin can reassign a reassignable task. Changing the approval group of a blocked group vote stays refused for external cases, also for admins (decided 2026-12-08). Resolve such a stage from the source application or by reassigning its tasks.

Designer can enable **Check required role?** on a user task. Workflow submission validates the role against the Gateway list of active workflow task roles. Workflow Service checks the role again when authorizing and completing tasks of external cases.

Apply Case API V21 and Workflow Service V38 through their migration gates before starting the new applications. Workflow Service V37 is already allocated. Mount the Gateway public key registry read-only at FEATURE_TRUST_FILE. Deploy Gateway and the owning service with the matching proof contract.

Pause external intake and new owning-service decisions, then drain or reconcile previously saved decisions before switching the services. A decision saved before this contract has no authorization record to retry.
