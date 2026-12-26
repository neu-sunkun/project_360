# Client 360 MFE

Self-contained contract-v1 module at `/clients/360`. Use only the injected host
API client through the Workbench gateway; domain services own data and decisions.

The client profile Compliance area includes CDB (Risk Management), PDPA and RWS
cards. CDB calls `/cdb/clients/{clientId}/accounts` for server-scoped GOLD account
membership, native CDB records and missing primary profiles. AML/CFT and tax flags
retain High/Standard/Not recorded semantics; native risk reasons remain separate.
Failures show Retry and never masquerade as an empty successful result.

Each existing CDB record links by native UUID and account family. Create uses the
selected server-provided GOLD account and family, preferring the account from the
current Client 360 route when available. Unknown account types cannot silently
default to Individual. All writes remain in the ordinary audited CDB editor.
No CDB credentials, static-data copies, sibling source imports or browser-to-service
calls are introduced. Existing PDPA/RWS behaviour and cards are unchanged.

Validate with `npm test`, `npm run build` and the manifest/artifact checks on the
workspace Node runtime. Integration fixtures use synthetic records only.
