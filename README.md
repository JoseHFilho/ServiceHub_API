# ServiceHub API

Projeto da disciplina de Desenvolvimento de API Back-End da UniEVANGÉLICA.
Implementa usuários, catálogo, ordens de serviço e avaliações com REST e GraphQL,
Spring Security, JWT, PostgreSQL, Flyway e OpenAPI.

## Executar a demonstração

Com Docker e Compose em execução, rode na raiz do clone.

```sh
docker compose up -d --build
docker compose ps
```

O primeiro build baixa as dependências e executa a suíte padrão com Java 25.
A API usa a porta 8090 no host, o banco PostgreSQL 16 usa a rede interna e o
Compose cria senhas do banco e uma chave JWT em volumes do próprio projeto.
O healthcheck de cada serviço indica quando está pronto.

| Acesso local | Uso |
| --- | --- |
| <http://localhost:8090/api/v1/info> | Verificação pública da API com `status: OK` |
| <http://localhost:8090/actuator/health> | Saúde pública da API e do banco com `status: UP` |
| <http://localhost:8090/docs> | Swagger UI público |
| <http://localhost:8090/api-docs> | Contrato OpenAPI público em JSON |
| `POST /graphql` | GraphQL autenticado com o mesmo Bearer JWT |
| `GET /actuator/metrics`, `GET /actuator/prometheus` | Métricas para ADMIN |

A bancada deve ser executada em uma cópia externa do frontend oficial. Rode
`node serve.mjs` a partir da pasta `frontend/` dessa cópia, abra
`http://localhost:5173` e informe `http://localhost:8090` como URL da API.
Para autorizar outras origens, configure `CORS_ALLOWED_ORIGINS` como lista
separada por vírgulas.

`docker compose down` preserva os dados e as credenciais. Os volumes são
identificados pelo projeto e pela versão principal do PostgreSQL. Use outro
projeto para validações isoladas e, caso a porta 8090 esteja ocupada, outro
`API_PORT`. Para configuração privada opcional, veja [.env.example](.env.example).
Instalações anteriores no PostgreSQL 15 devem usar suas credenciais e a
versão principal originais enquanto o upgrade ou a restauração é planejado.

Para criar o primeiro ADMIN, forneça `ADMIN_EMAIL` e `ADMIN_PASSWORD` no
ambiente privado antes de iniciar o serviço. `ADMIN_FULL_NAME` é opcional.
O cadastro público permite CLIENT e PROVIDER.

## Contrato REST v1

Todos os caminhos na tabela recebem o prefixo `/api/v1`. Rotas protegidas
recebem `Authorization: Bearer <accessToken>` retornado pelo login.

| Método e caminho | Acesso e operação |
| --- | --- |
| `GET /info` | Público. Versão e disponibilidade |
| `POST /auth/register`, `POST /auth/login` | Público. Cadastro e autenticação |
| `GET /auth/me` | Autenticado. Perfil da conta atual |
| `GET /users` | ADMIN. Lista paginada |
| `GET /users/{id}`, `PUT /users/{id}` | Titular ou ADMIN. Leitura e edição do perfil |
| `DELETE /users/{id}`, `PATCH /users/{id}/role`, `PATCH /users/{id}/active` | ADMIN. Administração da conta |
| `GET /services`, `GET /services/{id}` | Público. Catálogo e detalhe. Serviço inativo visível ao dono e ao ADMIN |
| `POST /services` | PROVIDER. O proprietário vem do token |
| `PUT /services/{id}`, `DELETE /services/{id}` | Dono ou ADMIN. Edição e desativação lógica |
| `POST /service-requests` | CLIENT ou PROVIDER. Contratação de serviço alheio, com cópia do preço |
| `GET /service-requests`, `GET /service-requests/{id}` | Participantes ou ADMIN. Histórico de ordens |
| `PATCH /service-requests/{id}/status` | Transição autorizada pelo estado e pelo papel na ordem |
| `POST /service-requests/{id}/reviews` | Contratante. Uma avaliação por ordem concluída |
| `GET /services/{id}/reviews`, `GET /reviews/{id}` | Público. Consulta de avaliações |

Listagens paginadas retornam `{content, page}` e limitam `size` a 100.
O catálogo aceita `category`, `providerId`, `minPrice`, `maxPrice` e
`q`. A lista de ordens aceita `status` e `role=client|provider`.
Erros REST v1 usam `application/problem+json` e incluem `type`, `title`,
`status`, `detail`, `instance` e `timestamp`. A validação pode incluir
`errors` por campo. O header `X-Request-Id` permite correlacionar resposta
e logs JSON do perfil `prod`.

O JWT usa HS256, validade padrão de 24 horas e versão de credenciais para
revogar tokens após mudanças de senha. A aplicação consulta a conta e o papel
atuais ao autenticar cada requisição. Login e cadastro aplicam limites
compartilhados no PostgreSQL e informam `Retry-After` ao responder 429.

### Compatibilidade e depreciação

Uma quebra de contrato inclui remover ou renomear rota ou campo, restringir
entrada antes válida ou alterar permissão, tipo, status ou significado em que
um consumidor depende. Mudanças incompatíveis passam por nova versão principal.
Quando houver substituição, a mudança será anunciada no README, no histórico da
versão e na OpenAPI com pelo menos 90 dias até a retirada. As respostas da
operação em depreciação terão `Deprecation` com a data da depreciação e `Sunset`
com a data da retirada. O aviso indicará o caminho de migração.

## Testes e CI

Com JDK 25, rode a suíte padrão usando o Maven Wrapper. Para incluir os testes
de integração PostgreSQL 16, ligue o Docker e use o perfil Testcontainers.

```sh
sh ./mvnw clean verify
sh ./mvnw -Ptestcontainers -Dpostgres.version=16 clean verify
```

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd -Ptestcontainers '-Dpostgres.version=16' clean verify
```

O Surefire executa a suíte padrão em `target/surefire-reports`. O Failsafe
executa os testes PostgreSQL em `target/failsafe-reports`, com bancos temporários
independentes do Compose. O relatório JaCoCo fica em `target/site/jacoco`.
O [workflow de CI](.github/workflows/ci.yml) publica os relatórios e verifica
a execução das duas suítes em push e pull request para a `main`.

## Publicação

O Dockerfile e o perfil `prod` estão preparados para um Web Service Docker
no Render com PostgreSQL gerenciado 16 na mesma região. A publicação depende
de acesso a um workspace Render, vínculo com o repositório e autorização para
criar o Web Service e o banco. Configure a porta do serviço e a checagem HTTP
em `/actuator/health`. Cadastre no ambiente do serviço os seguintes valores.

| Variáveis | Configuração |
| --- | --- |
| `SPRING_PROFILES_ACTIVE`, `SERVER_PORT` | `prod` e a porta do Web Service |
| `DB_URL` | JDBC para o host interno, por exemplo `jdbc:postgresql://<host-interno>:5432/<banco>` |
| `DB_USERNAME`, `DB_PASSWORD` | Conta restrita de execução |
| `SPRING_FLYWAY_USER`, `SPRING_FLYWAY_PASSWORD` | Conta proprietária do schema e das migrações |
| `DATABASE_MANAGE_RUNTIME_GRANTS` | `true` para que Flyway conceda à conta de execução os privilégios de domínio |
| `JWT_SECRET` | Chave estável com 32 a 128 bytes aleatórios codificados em Base64 |
| `CORS_ALLOWED_ORIGINS` | Origens explícitas dos clientes web |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_FULL_NAME` | Conta inicial, com nome opcional |

Crie a identidade de execução separadamente com CONNECT no banco e USAGE no schema.
A conta da aplicação precisa ficar sem CREATE no schema e sem propriedade de
objetos ou escrita no histórico Flyway. Configure os segredos na plataforma.
O Compose local é independente do banco gerenciado. Valide, na URL HTTPS
fornecida pelo Render, health, info e autenticação antes de registrar a publicação.
[Render Docker](https://render.com/docs/docker) · [Render Postgres](https://render.com/docs/postgresql-creating-connecting) · [Health checks](https://render.com/docs/health-checks).

## Arquitetura e histórico

Controllers tratam HTTP e convertem DTOs. Services concentram regras e
transações. Repositories fazem acesso ao banco via JPA. Flyway aplica mudanças
incrementais no PostgreSQL e Hibernate valida o schema com `ddl-auto=validate`.
GraphQL reutiliza os serviços e a autenticação do projeto.

[Diagnóstico da entrega](docs/diagnostico.md) · [Decisões de arquitetura](docs/adr/) ·
[GraphQL](docs/GRAPHQL.md) · [Testes](docs/TESTES.md) · [Guia Docker](docs/DOCKER.md) ·
[Guia de implantação](docs/PRODUCAO.md) · [Evidências históricas da entrega parcial](docs/ENTREGA_PARCIAL_AUDITORIA.md).
