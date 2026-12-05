# whatsapp-automation-backend

Spring Boot backend for WhatsApp automation (campaign jobs, webhooks, moderation).

## kubectl (VPS / k3s)

No PowerShell, aponte o kubeconfig da VPS:

```powershell
$env:KUBECONFIG = "C:\Users\enzod\.kube\config-vps"
```

Confirme o contexto:

```powershell
kubectl config current-context
kubectl -n whatsapp-system get pods
```

## MongoDB (port-forward)

O Mongo só é acessível dentro do cluster (`ClusterIP`). Para conectar do PC:

### 1. Obter a senha

```powershell
$env:KUBECONFIG = "C:\Users\enzod\.kube\config-vps"
kubectl -n whatsapp-system get secret backend-secrets -o jsonpath="{.data.MONGO_PASSWORD}"
```

Decodifique o Base64 (PowerShell):

```powershell
[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String("<valor-base64>"))
```

User padrão (ou o valor de `MONGO_USER` no mesmo secret): `root`  
Database: `whatsapp_logs`  
Auth DB: `admin`

### 2. Port-forward

Deixe este comando rodando:

```powershell
kubectl -n whatsapp-system port-forward svc/mongo 27017:27017
```

### 3. Conectar

URI (Compass / mongosh / VS Code):

```text
mongodb://root:<SENHA>@localhost:27017/whatsapp_logs?authSource=admin
```

```powershell
mongosh "mongodb://root:<SENHA>@localhost:27017/whatsapp_logs?authSource=admin"
```

Collections úteis:

```js
db.message_job_logs.find().sort({ polledAt: -1 }).limit(20)
db.moderation_logs.find().sort({ at: -1 }).limit(20)
```

> Não exponha o Mongo com NodePort/LoadBalancer público. Prefira port-forward ou túnel SSH.

## API — logs de message jobs

Consulta paginada dos logs em Mongo (`message_job_logs`).

### `GET /admin/logs/message-jobs`

**Auth:** header `X-Admin-Token` com o valor de `ADMIN_TOKEN`.

Porta local padrão: `8081`.

#### Query params

| Param | Tipo | Default | Descrição |
| --- | --- | --- | --- |
| `campaignId` | string | — | Filtra por campanha |
| `status` | enum | — | `POLLED`, `CLAIMED`, `COMPLETED`, `ERROR` |
| `jobId` | string | — | Filtra por job |
| `instanceName` | string | — | Filtra por instância Evolution |
| `scheduledFrom` | Instant (ISO-8601) | — | `scheduledAt >=` |
| `scheduledTo` | Instant (ISO-8601) | — | `scheduledAt <=` |
| `page` | int | `0` | Página (0-based; `< 0` → 400) |
| `size` | int | `20` | Itens por página (`<= 0` volta ao default; máx. `100`) |
| `sort` | string | `scheduledAt,desc` | Campo + direção (`asc`/`desc`) |

Campos de `sort` permitidos: `scheduledAt`, `polledAt`, `completedAt`, `createdAt`, `status`.

#### Exemplo

```bash
curl -sS -H "X-Admin-Token: $ADMIN_TOKEN" \
  "http://localhost:8081/admin/logs/message-jobs?page=0&size=20&sort=scheduledAt,desc"
```

Com filtros:

```bash
curl -sS -H "X-Admin-Token: $ADMIN_TOKEN" \
  "http://localhost:8081/admin/logs/message-jobs?status=ERROR&campaignId=<id>&scheduledFrom=2026-12-01T00:00:00Z&scheduledTo=2026-12-05T23:59:59Z"
```

#### Response `200`

```json
{
  "content": [
    {
      "id": "...",
      "jobId": "...",
      "campaignId": "...",
      "type": "send_message",
      "status": "COMPLETED",
      "createdAt": "2026-12-04T20:00:00Z",
      "scheduledAt": "2026-12-04T21:00:00Z",
      "polledAt": "2026-12-04T21:00:01Z",
      "claimedAt": "2026-12-04T21:00:02Z",
      "completedAt": "2026-12-04T21:00:10Z",
      "failedAt": null,
      "scheduleLagMs": 2000,
      "instanceName": "instance-1",
      "retryCount": 0,
      "errorMessage": null,
      "message": "...",
      "fileUrl": null,
      "mentionAll": false,
      "scheduleDate": "2026-12-04",
      "scheduleTime": "18:00",
      "groups": [
        {
          "groupId": "...",
          "status": "SENT",
          "at": "2026-12-04T21:00:05Z",
          "error": null,
          "evolutionMessageId": "..."
        }
      ],
      "evolutionMessageIds": ["..."]
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

#### Erros

| Status | Quando |
| --- | --- |
| `401` / `403` | Token admin ausente ou inválido |
| `400` | `page < 0`, sort inválido (campo ou direção) |
