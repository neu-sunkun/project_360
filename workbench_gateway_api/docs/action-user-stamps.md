# Action user stamps

Human-readable action stamps use the display name supplied by the verified Entra
identity (`User.actionName()`), with surrounding whitespace removed. If that name
is missing, the verified object ID is retained instead of substituting an email.
Request bodies and browser headers cannot choose the actor.

- RWS: `created_by`, `updated_by` and CREATE/UPDATE/DELETE audit `actor_username`.
- PDPA: `pdpa_updated_by` and CREATE/UPDATE/DELETE audit `actor_username` use the
  same display name, subject to the existing 50-character column validation.
- PIF: submitter, verifier, status history and audit display names share the same
  helper. Contact email remains a contact field.
- Gateway: trusted `x-user-name` uses the helper for downstream action metadata.
  `x-user-email` remains the email contract for contacts and notifications.
- Workflow/Cases and RBAC retain their stable Entra actor/object IDs for assignment,
  ownership and authorization; their directory-backed UI resolves display names.
- Sessions, exports, search preferences and inbox ownership retain their existing
  stable identity keys. Login UPN and token validation are unchanged.

This applies to future actions. Existing record stamps and immutable audit history
are preserved; no historical-data rewrite or schema migration is performed.

Validation: shared identity fallback tests; synthetic PostgreSQL RWS and PDPA CRUD
tests assert display names and unchanged actor IDs for create, edit and delete;
gateway tests verify trusted identity forwarding; PIF tests cover history/actors.
Release the API only using the existing local Compose files and private mounts.
