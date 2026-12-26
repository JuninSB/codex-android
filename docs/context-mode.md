# Context Mode no Codex Mobile

Em **Configurações → Integrações → MCP**, ative **Context Mode** com as conversas ociosas e a fila vazia. O serviço reinicia. A instalação usa o [pacote oficial 2.2.25](https://github.com/mksglu/context-mode/tree/v2.2.25), incluído no APK com a licença Elastic 2.0. Não há necessidade de npm, Git ou compilador instalado pelo usuário. A verificação usa o Codex e o Node do Ubuntu.

A opção instala um servidor MCP local com acesso ao projeto no Ubuntu e registra quatro hooks do Codex para início de sessão, prompts e uso de ferramentas. O histórico de trabalho e os dados indexados podem incluir comandos, textos e saídas do projeto. Evite indexar segredos. Eles ficam na home privada do Ubuntu, preservada pelo reparo do ambiente. Desativar restaura a configuração pelo instalador oficial e preserva os índices.

## Uso

- Peça “Use ctx_execute para contar as falhas no log e retornar apenas os nomes dos testes que falharam”.
- Para reutilizar documentação, peça “Indexe docs com ctx_index e busque autenticação com ctx_search”.
- Após compactar uma conversa, peça “Recupere o estado com ctx_resume e procure os resultados anteriores com ctx_search”. O resultado depende do que foi registrado pelos hooks e indexado na conversa.
- Para medir, peça “Mostre o relatório de ctx_stats”. O relatório mede bytes que deixaram de entrar no chat. A contagem de tokens faturados e os limites da conta vêm do Codex.

## Construção e teste isolado

O script `prepare-runtime.sh` chama `prepare-context-mode.sh`. Em builds com arquivos de runtime já preparados, execute `bash prepare-context-mode.sh` antes do Gradle, caso falte `build/runtime/assets/context-mode.tgz`. O script valida SHA-512 em downloads e no cache.

Com Node 24.15.0 ou superior e o Codex do aplicativo no PATH, na raiz do projeto, execute

```sh
CODEX_CONTEXT_SMOKE=1 node --test tests/context-mode.test.mjs
```

O teste cria uma home temporária, registra e confere a integração, indexa um log, reinicia o MCP e procura o marcador do log. Também testa recuperação do prompt e desativação. Não usa uma conta nem chama um modelo.

O instalador usa `CONTEXT_MODE_DATA_DIR=/root/.local/state/codex-mobile/context-mode-setup` apenas durante a configuração. Esse isolamento impede que a remoção desfaça instalações manuais feitas no diretório padrão. O pacote fica em `/opt/codex-mobile/context-mode/package`. A licença original está no arquivo `LICENSE` desse diretório.
