# ADR 001 — Render e PostgreSQL gerenciado

## Contexto

A demonstração local roda PostgreSQL 16 e a imagem Java 25 com Compose. A API
já aceita uma URL JDBC externa e o Actuator verifica a saúde da conexão. Uma
publicação precisa de HTTPS, healthcheck e persistência independente dos
containers da aplicação.

## Decisão

Preparar a publicação em um Web Service Docker no Render e usar um Render
Postgres 16 na mesma região. Reusar o Dockerfile e o perfil `prod`. O ingresso
HTTPS do serviço aponta para a API e monitora `/actuator/health`. Configurar
os dados de conexão, o JWT e o primeiro ADMIN como variáveis do serviço.

## Consequências

O banco pode ser mantido enquanto a imagem da API é atualizada. O deploy usa
o host interno do banco e requer a preparação de contas distintas para
Flyway e runtime. Uma publicação de fato requer um workspace com acesso ao
repositório e autorização para criar os dois recursos. O Compose continua sendo
a forma reproduzível de rodar o projeto localmente.

[Docker no Render](https://render.com/docs/docker) · [Conexão ao PostgreSQL gerenciado](https://render.com/docs/postgresql-creating-connecting).
