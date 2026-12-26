# Local Workbench build

Use PowerShell 7 from this repository. The local deployment keeps the Workbench URL at `http://localhost:5173` and the gateway at port `4000`. It uses the existing Workbench network, PostgreSQL, Redis, RabbitMQ, pgAdmin, and data volumes.

## Build and switch

On the original machine with the old stack still running, prepare the replacement images and capture the local configuration.

```powershell
./local-build/build.ps1
./local-build/prepare.ps1
./local-build/switch.ps1
```

The switch waits for the replacement containers to become ready and checks the existing HTTP routes. It keeps the original containers and backs up the Windows task definitions. A failed check restores their original containers and task actions. Run the switch when Gold Refresh and manual processing are idle.

The generated Compose file is `.local/project360/compose.json`. Treat the entire `.local` directory as private. It contains the connection settings and mounted credentials used by this installation. Rebuild individual services with `./local-build/build.ps1 -Services <service>` and use the generated Compose file for local operations.

Client 360 uses its existing read-only Gold connection when `GOLD_DATABASE_URL` is supplied. The local Centralised Address connection supplies the Account Segregation Code. The generated CDB configuration activates the existing local reader and writer roles on the `search-db` connection. Daily Processing uses the same Windows task triggers, database checkpoints, and shared inbound and outbound data directories.

## Roll back

```powershell
./local-build/switch.ps1 -Rollback
```

Run rollback while Daily Processing is idle. It stops the new containers, starts the retained originals, carries back processing history and pending-step state, and restores the old task actions. The PostgreSQL, RabbitMQ, Redis, export and PIF volumes stay attached to the existing data. Keep the retained containers and the private task backups until the new local installation has been accepted.
