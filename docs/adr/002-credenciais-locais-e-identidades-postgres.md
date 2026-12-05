# ADR 002 — Credenciais locais persistentes e identidades PostgreSQL distintas

## Contexto

O projeto já separava as contas de bootstrap, de migrations e de runtime,
mas dependia de um script PowerShell e de um arquivo privado materializado
antes de subir o Compose. A avaliação precisa reproduzir a instalação após
clonar, inclusive em outros sistemas operacionais.

## Decisão

Manter as três contas PostgreSQL e reutilizar `10-provision.sh`, o callback de
grants do Flyway e a proteção de privilégios do perfil `prod`. No Compose, um
serviço local grava as credenciais aleatórias uma única vez em volumes com o
nome do projeto e a versão principal do PostgreSQL. A API e o banco montam
os arquivos necessários em modo somente leitura. A credencial de bootstrap
fica em um volume acessível ao banco. Aceitar valores explícitos no ambiente
para cumprir a política de segredos da instalação.

## Consequências

`docker compose up -d --build` inicializa um ambiente limpo. O ciclo `down` e
`up` conserva o banco e a chave JWT. Os volumes de credenciais fazem parte da
instalação local e precisam acompanhar o banco quando houver restauração que
preserve as credenciais. A remoção de um volume é uma operação distinta da
reinicialização. O PaaS configura seus segredos externamente e usa as mesmas
validações de privilégios da aplicação.
