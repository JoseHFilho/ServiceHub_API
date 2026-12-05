# ADR 003 — Versionamento e depreciação

## Contexto

A bancada usa `/api/v1` com rotas e campos próprios. A aplicação em uso já
publica rotas REST sem versão e um schema GraphQL. Consumidores podem depender
dos caminhos, permissões e formatos anteriores.

## Decisão

Publicar o contrato REST desta entrega em `/api/v1`. Manter as rotas REST
legadas durante a transição e preservar o envelope de erros do GraphQL.
Aplicar no domínio compartilhado a correção da máquina de estados que
protege ordens em andamento.

Uma mudança incompatível remove ou renomeia rota ou campo, restringe uma entrada
antes válida, ou altera permissão, tipo, status ou significado de que um
consumidor depende. A evolução incompatível depois da v1 requer uma nova versão
principal.

Ao substituir uma operação, anunciar a mudança no README, nas notas da versão
e na OpenAPI, com o destino de migração e prazo mínimo de 90 dias até a retirada.
As respostas nesse período incluirão o header `Deprecation` com a data de
depreciação e `Sunset` com a data da retirada. As rotas legadas desta entrega
continuam sem data marcada para retirada.

## Consequências

Clientes podem migrar para v1 de forma gradual. Enquanto as duas interfaces
coexistirem, os serviços de domínio compartilhados evitam duplicação das regras
e os testes preservam os contratos de cada rota. O anúncio de retirada deve
indicar como validar a migração e a partir de quando a versão antiga sai do ar.
