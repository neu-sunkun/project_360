# Shared mailbox intake

The Workbench gateway owns `POST /api/webhooks/graph/mail`. It forwards Graph's
validation token to the private mailbox intake service at
`POST /internal/webhooks/graph/mail` using a dedicated service key. The intake
service returns the decoded token as plain text. Ordinary notification POSTs
receive `503` during this phase so Graph does not treat them as delivered.

This service uses no Graph credentials, subscriptions, database, or broker during
the handshake phase. Keep it on the internal Workbench network and publish only
the exact public gateway POST route when integrating live Graph delivery.

## Local Compose

1. Put a randomly generated base64url key of at least 32 bytes in the ignored
   `services/mailbox_intake_service/.local/gateway.key` file. Keep this key separate from PIF and Entra.
2. Run `docker compose up -d --build --wait mailbox-intake` from this directory.
   It joins `workbench_appshell_default` and publishes no host port.
3. Add `compose/compose.graph-mail.yml` to the active gateway's Compose files and
   set `GRAPH_MAIL_INTAKE_KEY_FILE_HOST` to the absolute path of the same key
   file when building and replacing the gateway. Retain its existing overlays.
4. Send a simulated Graph validation POST through the gateway.

   ```powershell
   curl.exe -i -X POST 'http://localhost:4000/api/webhooks/graph/mail?validationToken=local%2Bgraph%20test'
   ```

   Expect `200 OK`, `Content-Type: text/plain`, and the exact body `local+graph test`.

For EKS, the callback is `https://<graph-reachable-host>/api/webhooks/graph/mail`.
The shared service and private key mount must be deployed before enabling the
route there. Use a Graph-reachable HTTPS ingress for that path and omit query
strings from callback access logs. Supply the URL as `notificationUrl` in the
Microsoft Graph subscription when notification delivery is ready.
