# CDB Third Party outbound definition

For the service release, see the [CDB owner directory](../../cdb_service/processing/outbound/README.md).

`definition.json` and `export.sql`: the shared CSV definition and query for the daily Third Party file, from the CDB
daily-processing package. The CDB job reads them only when `cdb.outbound.enabled` is true.
