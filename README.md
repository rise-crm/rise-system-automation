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
