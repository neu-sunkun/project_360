# Availability & Delegation: user and module guide

**Audience:** Internal staff using Workbench, supervisors, HODs and support teams.
**Source reviewed:** 26 October 2026; independent `mfe-delegation` UI version 1.3.3.

This guide describes the current implementation, including how to use it, its rules and its limitations. The latest change allowing every module user to view department colleagues' periods is prepared in source but has not been deployed in the latest recorded local release attempt. EKS rollout and signed-in acceptance of that change are not confirmed. Screens in an older deployment may differ.

## 1. Purpose and key concepts

The module records when you are unavailable and optionally arranges temporary cover for your assigned approvals and reviews. Open **Administration > Availability & Delegation** in Workbench. The module route is `/my/availability`.

| Term | Meaning |
| --- | --- |
| Unavailable period | Your recorded absence, with a required start and end. It can exist without any cover. |
| Owner / original user | The person whose unavailable period and original tasks are being covered. |
| Primary delegate | The person selected to cover eligible tasks during that period. |
| Group scope | A selected Entra group saved with one primary delegate. This is the current implementation of a business-group scope. |
| Department | The current department value in Entra. It is separate from Entra group membership. |
| Needs attention | A task could not be covered safely, or existing cover could no longer be verified. |

You do **not** need pending tasks to record absence or arrange cover. RBAC and today's pending-task count are not used to decide whether you may need cover later. RBAC still controls access to protected functions.

## 2. What the module can do

| Capability | Current behaviour |
| --- | --- |
| Independent unavailability | Save absence without selecting a delegate. |
| Scheduled or current cover | Activate cover during the saved window and expire it automatically. |
| Existing and future tasks | Cover eligible approvals/reviews already assigned to you and those created or assigned to you during the window, including reusable child workflows. |
| Several group scopes | Save up to ten distinct Entra group scopes per period, with one primary delegate per scope. |
| Searchable delegate selection | Search within the dropdown. Results are ordered alphabetically by display name before paging. |
| Conflict detection | Detect overlapping absence, unavailable nominees, ambiguous nominees and failed eligibility checks. |
| Edit and cancellation | Let the owner change an eligible active/scheduled period or cancel it. |
| Department visibility | Let authenticated module users view colleagues' periods in their own exact current Entra department. |
| Personal alerts | Publish personal delegation alerts through the existing Workbench inbox when its delivery channel is configured and operational. |
| Audit evidence | Retain append-only evidence and expose an authorized, searchable pending-task audit view and CSV export. |
| Independent frontend release | Build and deploy `mfe-delegation` separately from Cases and the Workbench shell, subject to compatible API contracts and release gates. |

An independent frontend still uses the Workbench session, gateway, directory and Workflow Service. A new backend contract can require a coordinated backend release.

## 3. Who can do what

| Action | Ordinary module user | Supervisor / HOD | Superadmin |
| --- | --- | --- | --- |
| Create, edit or cancel own periods | Yes | Yes | Yes |
| Create, edit or cancel another person's period | No | No | No |
| View colleagues' periods in exact same department | Yes | Yes | Yes |
| View every department's periods | No | No | No |
| Read additional evidence about another owner | No | Within the permitted same-department scope | Within the permitted same-department scope |
| See **Covering others** navigation | No | Yes, within permitted scope | Yes, within permitted scope |
| Nominate across departments for own period | No | No, unless also a current superadmin | Yes, with all other eligibility checks retained |

Reviewer roles are `sup`, `supervisor`, `hod` and `superadmin`. Their additional read permissions do not permit editing another person's schedule. Being named as a delegate or appearing as an actor in an event does not, by itself, grant access to another owner's audit.

Department availability excludes your own rows; use **My availability** for those. Missing or unverified department information prevents colleague viewing rather than broadening the results. Ordinary staff can receive and act on eligible delegated tasks even though **Covering others** is not shown to them.

## 4. Delegate-selection policy

For ordinary selection, both owner and delegate must:

- Be enabled internal Entra **Member** accounts with country set to **Singapore**.
- Have the exact same, nonempty Entra department.
- Belong to the selected shared Entra group, including supported transitive membership.

The delegate must also be someone other than the owner and have no recorded unavailability overlapping the requested window. Eligibility is checked on save, during processing and when a delegated decision is attempted.

All readable Entra groups to which the owner belongs are available; there is no separate approved-group whitelist in this release. An Entra group is not automatically a department, an RBAC role or proof of approval authority. Groups with similar names or identical members remain different scopes because their object IDs differ. The module does not identify which duplicate-looking group is the organisation's preferred business group.

A current RBAC superadmin may nominate across departments **for their own period**. Singapore, account status, shared-group membership, availability and task checks still apply. That exception does not grant department-wide write access or organisation-wide schedule visibility.

## 5. How to use

### 5.1 Record unavailability without cover

1. Sign in to Workbench and open **Administration > Availability & Delegation**.
2. Select **My availability** and click **Add New unavailable period**.
3. Check the displayed country and department. Contact the directory administrator if they are incorrect.
4. Enter **From date** and **To date**. Both are required.
5. If **All day** is available, keep it selected for whole-day absence. Otherwise, clear it and enter **Start time** and **End time**.
6. Leave **Arrange cover for my assigned approvals and reviews** unchecked.
7. Optionally enter a short operational change reason. Do not include medical or sensitive leave details.
8. Click **Save unavailable period** and wait for the processing message to finish.
9. Check the saved row and its status in **My availability**.

This records absence without assigning work to anyone. No pending-task check is required. Missing department or group data need not prevent absence-only saving if the required account profile can still be verified.

### 5.2 Record unavailability with cover

1. Follow the date/time steps above.
2. Select **Arrange cover for my assigned approvals and reviews**.
3. Select a **Shared Entra group**.
4. Open **Primary delegate**, enter a name in the search field and select an eligible person. Use **Next delegates** or **Previous delegates** when needed.
5. If another distinct group needs its own cover rule, click **Add another group cover** and select its group and primary delegate. The maximum is ten scopes.
6. Review every selected person and group, then click **Save unavailable period**.
7. Check the saved period, **Cover needs attention** messages and relevant tasks. Saving the period does not prove that every task has already transferred successfully.

Use one primary delegate per selected group. Different groups may have different delegates only where task matching can resolve a single nominee. If several scopes match the same task and nominate different people, processing pauses instead of choosing someone automatically.

### 5.3 Understand dates and times

All dates and times use **Asia/Singapore**.

| Selection | Meaning |
| --- | --- |
| All day: From 10 Nov, To 12 Nov | Includes all of 10, 11 and 12 November; ends at midnight starting 13 November. |
| Timed: 10 Nov 09:00 to 10 Nov 17:00 | Starts at 09:00 inclusive; authority ends at 17:00 exclusive. |
| Adjacent timed windows | One may start exactly when another ends; the intervals do not overlap. |

Examples illustrate date semantics, not dates to copy. New periods cannot be backdated. New timed starts may use the current whole minute or a future minute; the end must be later than the start. Changing the start in a new timed form sets the end one minute later, so review and adjust the end before saving.

Timed controls appear only when the deployment has enabled that capability. All-day **From** and **To** may be the same date. Your own non-cancelled periods cannot overlap. An active period's original start cannot be moved, and an existing precise period must not be converted into a date-only period that loses its times.

### 5.4 Edit your own period

1. Find the row in **My availability** and click **Edit** when offered for an active or scheduled period.
2. Adjust the permitted dates, end time or cover selections.
3. Optionally explain the change, then click **Save unavailable period**.
4. Wait for processing and review the refreshed result.

Changes are revalidated. If another change has made your editor stale, refresh and reopen it before retrying; the system will not silently overwrite the newer revision. **Close editor** leaves unsaved changes unapplied.

### 5.5 Cancel your own period

1. Find your active or scheduled period and click **Cancel**.
2. Review the warning and optionally enter a **Cancellation reason**.
3. Click **Confirm cancellation** to proceed, or **Keep schedule** to retain it.
4. Wait for the result and verify the period now shows **Cancelled**.

Cancellation ends temporary authority. Unfinished tasks return to the original assignee during reconciliation only where their current assignment still matches the recorded delegate. Independent authorized reassignments are preserved. Completed decisions are never undone. Cancellation retains historical evidence.

While save/cancel is processing, the module blocks repeated interaction until the command and refresh finish. Closing the browser does not undo an already accepted change. After an uncertain network outcome, refresh and check the existing record before submitting again.

### 5.6 View department colleagues' availability

1. Open **Department availability**.
2. Optionally enter **Person name**, **Period from**, **Period to** or **Status**.
3. Click **Search periods**. Date filters find periods that overlap the selected range, including both dates.
4. Use the paging controls for further results; each page contains at most 25 periods.
5. Click **Clear filters** to remove filters, or **Refresh** to request current data.

The table is read-only for colleagues, including supervisors and superadmins. Status ordering is **Active**, **Scheduled**, **Ended**, then **Cancelled**, followed by person name and stable tie-breakers. Future scheduled periods remain visible. Do not assume every colleague change appears instantly in an already-open table.

### 5.7 Work as a delegate

1. Review any personal alert and open the relevant assigned approval/review through the normal task or Cases screen.
2. Check the case and task context, then use the available approval/review action.
3. If authority is no longer valid, stop and ask the original owner to correct their cover arrangement.
4. Record your own unavailable period if you will be absent. Do not rely on delegating your tasks to forward someone else's covered work.

Existing task authorization and business rules continue to apply. Selection as a delegate is not permission to access unrelated cases or tasks.

### 5.8 Investigate a conflict

1. Read **Cover needs attention** and open **Audit history**.
2. Identify the affected task, original owner, nominee and event status.
3. The original owner should correct their own saved cover, choose an eligible replacement, remove conflicting scopes or cancel their own period as appropriate.
4. A supervisor/HOD may help investigate within their read scope and coordinate a correction, but cannot edit another owner's period.
5. Refresh and verify recovery before assuming the work is covered.

Transient directory or delivery failures may recover on retry. An invalid nominee or ambiguous policy needs a user/policy correction; waiting alone does not fix it.

### 5.9 Search and export audit evidence

1. Open **Audit history**.
2. Enter relevant filters: **Person name or event description**, **Case number**, **Event action**, **Status**, **Audit from date** and/or **Audit to date**.
3. Click **Apply audit filters** before exporting; export uses the applied filters.
4. Click **View event details** to inspect the original user, delegate, historical period, task and before/after evidence.
5. Click **Export filtered audit CSV** to download matching authorized rows. If the result exceeds 5,000 rows, narrow the filters and retry.

The screen displays Singapore time; CSV timestamps use UTC. **Period reference** on a period row exposes its ID and revision for support.

**Audit visibility limitation:** The current public list and CSV show evidence associated with currently active pending tasks, including cover that needs attention. Events for completed, cancelled, suspended or missing tasks, and configuration-only events, are retained in the database but are not exposed through this public pending-task view. An empty screen is not proof that no audit evidence exists.

For a fuller historical investigation, give the authorized support team the period reference, case/task reference, approximate Singapore date/time and observed action. Support must use a controlled, authorized backend investigation; this module has no general end-user full-history export. Ordinary users see their own period evidence; reviewer access to other owners' evidence remains department-scoped.

## 6. How processing works

1. **Authenticate:** Workbench verifies the signed-in session. In the current Entra mode, Workflow Service also independently validates the forwarded user token. Identity and privilege are established server-side.
2. **Validate and save:** Check account eligibility, intervals, ownership, revision and optional nominees; persist the period and rules with durable processing/audit records.
3. **Activate and reconcile:** At the effective time, background processing finds eligible original assignments and applies unambiguous cover. New assignment events also trigger work.
4. **Recheck decisions:** Before allowing a delegated action, verify the effective interval, current identity and eligibility again. A stale task assignment alone grants no authority.
5. **Expire or cancel:** Stop temporary authority at the boundary and reconcile unfinished assignments, preserving independent reassignment.
6. **Retain evidence and retry:** Record outcomes, retry recoverable failures and deliver personal alerts through the configured inbox channel.

Events accelerate processing; an existing fallback normally runs every 60 seconds. Retries, directory latency and operational faults mean this is not a guaranteed 60-second completion SLA. Exact expiry is enforced at the decision boundary even if assignment reconciliation has not yet finished.

| Period status | Meaning |
| --- | --- |
| Scheduled | Saved; the start has not arrived. |
| Active | The unavailable interval is in effect. This does not guarantee every task has successful cover. |
| Ended | The interval has reached its end. |
| Cancelled | The owner cancelled the period. |

Task-cover statuses such as **Active**, **Needs attention**, **Returned** and **Superseded** describe a task transfer, not the period itself.

## 7. Important scenarios

| Scenario | Expected behaviour |
| --- | --- |
| No tasks are pending when absence is saved | The period and optional cover are allowed; eligible future assignments can be covered during the window. |
| A delegates to B; B later records absence and delegates to C | B's absence is allowed. A's covered task needs attention and may still show B as assignee while action is blocked. It does not automatically move to C or return to A merely because B became absent. A must correct or cancel A's own cover. B's own original tasks may be covered by C. |
| A → B → C → A for overlapping periods | Delegation is not recursive. Selecting an already unavailable A fails nominee-availability checks; a later absence also invalidates affected cover. No circular task forwarding is performed. |
| Two matching scopes nominate different people | The task needs attention; no arbitrary nominee is selected. |
| Delegate loses eligibility | Required processing/decision checks fail safely; invalid cover must be corrected. |
| Directory cannot be reached | Required verification reports an error or is retried. It does not treat the outage as permission to proceed. Own period-list reads do not require Graph, although page metadata and saves can still require directory access. |
| A task was independently reassigned after cover | Automatic return does not overwrite that independent assignment. |
| Period expires before a delegate clicks Approve | The expired delegation cannot authorize the action, even if an old screen still shows the task. |
| Task finishes during cover | Its completed decision remains; expiry/cancellation does not reopen it. |

## 8. What cannot be done in this release

- Approve leave, calculate leave balances, manage attendance or synchronize an HR/calendar out-of-office setting.
- Infer future responsibility solely from RBAC or the number of tasks currently pending.
- Select several simultaneous primary delegates for one saved group scope or split one task among multiple delegates.
- Automatically choose a fallback nominee, forward delegated work through a chain or make approval/review decisions automatically.
- Automatically claim unassigned candidate queues, cover designer **TEST** tasks, or replace group-voting members with delegates. Group-voting tasks retain their fixed voter snapshot.
- Cover arbitrary task types such as submission or acknowledgement merely because the owner is unavailable.
- Change approval counts, deadlines, published workflows or running workflow version pins through this module.
- Let a supervisor, HOD or superadmin edit someone else's unavailable period.
- Let ordinary users browse other departments or another owner's audit simply because they are colleagues or delegates.
- Provide a department calendar/grid or general full-history audit export; department availability is currently a paged table.
- Guarantee instant task transfer, instant colleague-table updates or alert delivery when dependent services are unavailable.
- Add financial approval limits or business-specific separation-of-duties rules merely by matching Entra department/group membership. Those need explicit policy integration; existing task controls remain authoritative.

## 9. Audit retention and troubleshooting

Audit evidence is append-only. It retains event identity/time, actor, original owner, delegate where applicable, period/rule/task/process references, selected scope, reason, outcome, trace context and before/after values as relevant to the event. Historical period dates are taken from evidence valid at the event time, rather than today's edited period. Raw evidence remains retained even when the simplified public view does not display every field or record.

The module does not put full process variables, workflow XML, credentials or exception stacks into delegation audit. Operational work cleanup is separate from immutable audit retention.

| Symptom | What to check or do |
| --- | --- |
| Cover checkbox is disabled | Check Singapore/internal/enabled account status, department and any displayed group lookup error. Absence without cover may still be possible. |
| Expected delegate is missing | Check the selected shared group, exact department, account status/country, dates and nominee's recorded absence. Search and page through results. |
| Similar groups show the same members | Confirm the intended group's object ID with the group owner; membership similarity is not an active-use indicator. |
| Department view is empty | Clear filters; verify your current department and whether colleagues have saved periods. A directory/read error should be handled as an error, not an empty department. |
| Period is Active but task did not transfer | Check task type, original assignment, group matching, Needs attention and background processing. |
| No notification arrives | Check the inbox delivery configuration and processing. An alert is a convenience; verify the saved period/task directly. |
| Old event is absent from Audit history | Check filters, owner scope and whether its task is still pending. Request authorized historical investigation when needed. |
| Save outcome is uncertain after a timeout | Refresh and inspect the period/revision before retrying, to avoid duplicate intent. |

## 10. Suggested user acceptance checks

- Save absence with no cover and no pending task.
- Save an eligible same-department/shared-group nominee; verify an existing and a later assigned approval/review.
- Reject self-selection, overlapping owner periods and an unavailable nominee.
- Verify activation, exact end boundary, cancellation and preservation of independent reassignment.
- Record a nominee's later absence; verify Needs attention and that another person's covered task does not chain onward.
- Verify ordinary users see only their department colleagues and cannot edit them.
- Verify supervisor/superadmin roles cannot bypass another owner's write restriction.
- Verify group-voting and TEST tasks remain outside automatic cover.
- Search pending-task audit, inspect details and export the applied filters; confirm completed-task evidence is retained through authorized backend investigation.
- Verify stale revision handling, uncertain-write recovery and personal alert delivery in the target environment.

## 11. Technical references

- [Detailed feature policy and implementation notes](availability-delegation.md)
- [ADR-017: independent availability and delegation](decisions/ADR-017-independent-availability-delegation.md)
- [ADR-018: delegation Entra authentication](decisions/ADR-018-delegation-entra-token-authentication.md)
- [ADR-020: timed periods and durable event work](decisions/ADR-020-timed-delegation-event-work.md)
- [ADR-021: Workflow/Cases live RBAC](decisions/ADR-021-workflow-cases-live-rbac.md)
- [Deployment authentication and trust requirements](delegation-eks-trust.md)

This guide is documentation only. It does not provision access, change directory values, deploy services or prove that a target environment has the latest implementation.
