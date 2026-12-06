# Executar ServiceHub com Docker

O ambiente inclui a API, PostgreSQL e um inicializador de credenciais que
encerra após gravar os segredos locais. O Dockerfile compila com Maven
Wrapper/JDK 25, executa a suíte padrão e copia o JAR para JRE 25. A execução
requer Docker com containers Linux e Compose. A primeira construção baixa
imagens e dependências.

## Preparar e iniciar

Na raiz do repositório:

```powershell
docker compose up -d --build
docker compose ps
Invoke-RestMethod http://127.0.0.1:8090/actuator/health
```

O inicializador gera senhas do banco e `JWT_SECRET` em volumes do projeto.
O arquivo `.env` é opcional para personalizar a instalação. O script
`prepare-env.ps1` gera um arquivo privado sem sobrescrever um existente.
`docker compose config --quiet` valida a configuração sem expor os valores.

| Variável | Uso/padrão |
| --- | --- |
| `COMPOSE_PROJECT_NAME` | `servicehub-stack`; identifica containers, redes e volume |
| `SERVICEHUB_IMAGE` | `servicehub-api:java25`; tag local da imagem |
| `POSTGRES_MAJOR` | 16; os volumes de 15 e 16 são distintos |
| `DB_NAME` / `DB_USERNAME` | `servicehub` / `servicehub_app` |
| `DB_PASSWORD` | Gerada no volume local se a variável estiver vazia |
| `SPRING_PROFILES_ACTIVE` | `prod` por padrão |
| `API_BIND_ADDRESS` / `API_PORT` | `127.0.0.1` / 8090 no host |
| `SERVER_PORT` | 8080 dentro do container |
| `JWT_SECRET` | 32–128 bytes aleatórios em Base64. Gerada no volume local por padrão |
| `JWT_TTL` / `JWT_ISSUER` | `24h` / `servicehub-api` |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` no Compose |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` | Par opcional para provisionar o primeiro ADMIN |
| `POSTGRES_PORT` | 55433; só usado no override opcional de acesso JDBC pelo host |

A API recebe `DB_URL=jdbc:postgresql://postgres:5432/<DB_NAME>`, calculada pelo
Compose. `postgres` é o nome do serviço na rede interna. Não use localhost
para conectar a API ao outro container. PostgreSQL não publica porta por
padrão. A API participa da rede interna do banco e de uma rede de acesso
separada, publicando somente sua porta em loopback.

O volume padrão é `servicehub-stack-postgres-16-data`. O nome inclui projeto
e major; `-p` prevalece sobre o nome do arquivo de ambiente. O projeto antigo
`servicehub-api` e seu volume `servicehub-api_servicehub-postgres-data` não
são reutilizados automaticamente pela configuração nova.

Os endpoints de saúde são públicos e agregados, sem detalhes de infraestrutura
em `prod`. O healthcheck PostgreSQL usa `pg_isready`; o da API usa uma pequena
classe Java, presente na imagem real, sem depender de curl/wget instalado.
`depends_on: service_healthy` aguarda o banco antes de iniciar a API.

## Login e chamadas HTTP sem exibir o token

Cadastros públicos criam CLIENT ou PROVIDER. O exemplo cria um CLIENT local e
guarda as credenciais em variáveis da sessão.

```powershell
$base = 'http://127.0.0.1:8090'
$credential = Get-Credential -Message 'E-mail e senha com maiúscula e dígito, de 8 a 72 bytes UTF-8'
$signup = @{fullName='Conta local';email=$credential.UserName;password=$credential.GetNetworkCredential().Password;role='CLIENT'} | ConvertTo-Json
$user = Invoke-RestMethod "$base/api/v1/auth/register" -Method Post -ContentType 'application/json' -Body $signup
$body = @{email=$credential.UserName;password=$credential.GetNetworkCredential().Password} | ConvertTo-Json
$login = Invoke-RestMethod "$base/api/v1/auth/login" -Method Post -ContentType 'application/json' -Body $body
$headers = @{Authorization="Bearer $($login.accessToken)"}
Invoke-RestMethod "$base/api/v1/auth/me" -Headers $headers
$graphql = @{query='{services(page:{size:5}){content{id title price} totalElements}}'} | ConvertTo-Json
Invoke-RestMethod "$base/graphql" -Method Post -Headers $headers -ContentType 'application/json' -Body $graphql
```

Use `/docs` e `/api-docs` para explorar o Swagger e o OpenAPI públicos. Nas
rotas privadas, envie o JWT no header Authorization. GraphiQL e introspecção
permanecem fechados em produção. Exemplos REST estão no README e os documentos
GraphQL estão em [GRAPHQL.md](GRAPHQL.md).

## Logs, reinícios e parada

```powershell
docker compose --env-file .env logs --tail 100 api
docker compose --env-file .env logs --tail 100 postgres
docker compose --env-file .env restart api
docker compose --env-file .env restart postgres
docker compose --env-file .env ps
docker compose --env-file .env stop
# Retomar os mesmos serviços e o mesmo volume:
docker compose --env-file .env up -d --no-build --wait
```

`stop` preserva containers e volume. Não use `down -v` para parar a instalação.
Não use prune/reset como rotina de manutenção. A política `unless-stopped`
reinicia processos que encerram inesperadamente; ela não reinicia um processo
apenas por estar unhealthy. A dependência com `restart: true` pode reiniciar
a API quando o banco é reiniciado explicitamente pelo Compose.

Em queda real do banco, o processo da API permanece ativo e o health passa
a DOWN/503. Hikari pode recuperar as conexões quando o banco volta. O timeout
de conexão em `prod` é 3 segundos; isso não é um mecanismo de fila/retry de
mutações e chamadas durante a indisponibilidade podem falhar. Não repita uma
escrita sem avaliar se ela foi confirmada.

Use porta de host fixa para clientes persistentes. `API_PORT=0`, usado nos
testes para evitar colisões, deixa o Docker escolher a porta e ela pode mudar
após restart. Consulte `docker compose --env-file .env port api 8080` novamente
nessa situação; substitua 8080 se alterar SERVER_PORT.

## Backup e restauração em banco novo

Estes são procedimentos manuais; não foram executados no banco original.
Proteja os dumps, que podem conter dados privados e hashes de senha.
O diretório `backups/` está ignorado pelo Git e pelo contexto Docker.

Backup do projeto selecionado pelo `.env`, sem redirecionar binário pelo
pipeline do PowerShell:

```powershell
$null = New-Item -ItemType Directory -Force backups
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backup = Join-Path (Get-Location) "backups/servicehub-$stamp.dump"
docker compose --env-file .env exec -T postgres sh -c 'umask 077; pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f /tmp/servicehub-backup.dump'
if ($LASTEXITCODE -ne 0) { throw 'Backup falhou' }
$db = docker compose --env-file .env ps -q postgres
docker cp "${db}:/tmp/servicehub-backup.dump" $backup
if ($LASTEXITCODE -ne 0) { throw 'Cópia do backup falhou' }
```

Restaure primeiro em **outro projeto com volume novo**:

```powershell
.\scripts\prepare-env.ps1 -Path .env.restore -ProjectName servicehub-restore -ApiPort 8081 -PostgresVersion 15
$restore = @('compose','--project-name','servicehub-restore','--env-file','.env.restore')
docker @restore config --quiet
docker @restore up -d --wait postgres
$target = docker @restore ps -q postgres
docker cp $backup "${target}:/tmp/servicehub-restore.dump"
docker @restore exec -T postgres sh -c 'pg_restore --exit-on-error --no-owner --no-privileges --role "$DB_MIGRATION_USERNAME" -U "$POSTGRES_USER" -d "$POSTGRES_DB" /tmp/servicehub-restore.dump'
if ($LASTEXITCODE -ne 0) { throw 'Restauração falhou; interrompa antes de iniciar a API' }
docker @restore up -d --build --wait
```

Esse destino deve estar vazio. Não foi incluído `--clean` para apagar objetos
existentes. Valide contagens, histórico Flyway, índice V6, health, login e fluxos
antes de mudar os clientes. Conserve o ambiente anterior para rollback.

Para migrar o ambiente original, obtenha autorização operacional, faça backup
com a ferramenta da versão de origem, restaure/valide em uma instalação nova
e planeje a janela de aplicação de V5/V6. V5 pode bloquear tabelas e recusar
dados inválidos; V6 reconstrói índice e bloqueia escritas durante a construção.
Não execute esses passos automaticamente contra `servicehub-db`.

## PostgreSQL 15 e 16

Para uma instalação **nova** com PostgreSQL 16:

```powershell
.\scripts\prepare-env.ps1 -Path .env.pg16 -ProjectName servicehub-pg16 -PostgresVersion 16 -ApiPort 8082
docker compose --project-name servicehub-pg16 --env-file .env.pg16 config --quiet
docker compose --project-name servicehub-pg16 --env-file .env.pg16 up -d --build --wait
```

Para 15, utilize outro arquivo/projeto com `-PostgresVersion 15`.
O volume recebe sufixo `postgres-15-data` ou `postgres-16-data` e os dados
da outra instalação não são importados automaticamente. **Mudar a tag da imagem
não atualiza um banco existente.** Para 15→16, use dump/restore ou um processo
planejado de pg_upgrade com ferramentas compatíveis, backup e validação; não
conecte PostgreSQL 16 ao diretório de dados 15.

Trocar DB_PASSWORD no `.env` também não altera a senha de um cluster já
inicializado. Uma rotação exige procedimento coordenado no banco e na API.
Guarde os valores reais em mecanismo de segredos apropriado para produção.

## Atualizar a API preservando dados

```powershell
# Antes: backup validado e revisão das migrations novas.
docker compose --env-file .env build api
docker compose --env-file .env up -d --no-deps --no-build --wait api
Invoke-RestMethod http://127.0.0.1:8090/actuator/health
```

Mantenha projeto, major do PostgreSQL, volume e variáveis consistentes.
Não altere migrations já aplicadas. Preserve a imagem anterior para rollback;
rollback da imagem não desfaz migrations de banco. A configuração fornecida
é para execução local/reproduzível: acesso externo requer HTTPS em proxy ou
infraestrutura equivalente, controle do Docker host e gestão de segredos.

## Desenvolvimento com JAR no host

Esta alternativa exige JDK 25+ local. O override opcional publica somente o
banco em loopback; `up ... postgres` não inicia a API do Compose:

```powershell
docker compose --env-file .env -f compose.yaml -f compose.host-db.yaml up -d --wait postgres
# Leia apenas variáveis conhecidas, sem executar o conteúdo do .env como código:
Get-Content .env | ForEach-Object {
    if ($_ -match '^(DB_USERNAME|DB_PASSWORD|JWT_SECRET|JWT_TTL|JWT_ISSUER)=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')
    }
}
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:55433/servicehub'
./mvnw.cmd clean verify
java -jar target/servicehub-api-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev
```

O exemplo considera DB_NAME e POSTGRES_PORT padrão. Ajuste DB_URL se alterá-los.
Em Linux/macOS, use `sh ./mvnw` e exporte as variáveis do ambiente.

## Repetir as validações isoladas

```powershell
# Clone limpo, projeto e volumes próprios e porta usada pela bancada:
docker compose -p servicehub-verificacao up -d --build --wait
docker compose -p servicehub-verificacao ps
Invoke-RestMethod http://127.0.0.1:8090/api/v1/info
# Matriz Java 25/Testcontainers independente do Compose da aplicação:
.\scripts\verify-tests-java25.ps1
```

Para verificar persistência, crie uma conta pela API, rode
`docker compose -p servicehub-verificacao down` e suba o mesmo projeto. O
login da conta deve continuar funcionando. A validação das operações REST
v1 usa a bancada descrita no README. O script `verify-compose.ps1` e as
evidências da Etapa 8 registram a validação de versões anteriores.

O verificador de testes usa o estágio JDK, monta o socket Docker para criar
os próprios containers Testcontainers e, se disponível, monta o cache Maven
local somente para leitura. No Docker Desktop, utiliza
`TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal`. Sem cache local, baixa as
dependências no container descartável. Se o cache do host estiver incompleto,
use `-NoHostCache` para baixar as dependências no container, sem modificá-lo.
Esses mounts não existem no serviço
da API e a imagem final não contém JDK, Maven ou bibliotecas de teste.

Resultados da versão atual em [diagnostico.md](diagnostico.md).
