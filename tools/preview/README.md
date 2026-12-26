# Prévia de componentes em Linux

Execute `tools/preview/test.sh` com Bash, JDK 17, Python 3.9+, curl, fontconfig e fontes instaladas no Linux ARM64 ou x86-64. A primeira execução consulta o cache do Gradle e baixa as dependências ausentes do Maven Central e do Google Maven. Os arquivos temporários, as classes e os PNGs ficam em `.build/preview/`. O script não usa o Gradle do app, a conta ou os dados do aparelho.

As imagens são renderizadas com Compose Desktop 1.7.3, Skiko e ImageComposeScene, em densidade 2. O script copia os composables de conversa, atividades, configurações, arquivos, uso, navegação lateral e Markdown. Os ícones vêm dos recursos do projeto. A cena de chat força a expansão de um diff com dados fictícios para inspecionar o componente. Há prévias para larguras de 320, 390 e 900 dp.

São prévias de componentes. A aplicação Android ainda precisa ser verificada no dispositivo. As fontes, o recorte do texto, os gestos, o teclado, as barras do sistema e as janelas nativas podem ter outras dimensões e comportamento. Os adaptadores de teste em Glue.kt e prepare.py substituem o ViewModel e os serviços específicos de Android, como mídia, permissões e navegação externa. Esse teste não mede o desempenho do APK nem comprova a execução das ferramentas. A conta, os limites, as conversas, as saídas do terminal e o consumo de contexto são dados de teste definidos em fixtures.py.

## Simulação Android 15

O teste opcional em `android/` usa o [Robolectric 4.18.1](https://github.com/robolectric/robolectric/releases/tag/robolectric-4.18) com gráficos nativos, API 35, tela de 390 × 844 dp e acesso compartilhado negado. Abre a MainActivity, toca no botão de configuração e usa dados de teste para renderizar os componentes Android do explorador, configurações e conversa. Os PNGs ficam em `.build/android-sim/`. O teste não instala o APK e não conecta uma conta. Não substitui testes de PRoot, Shizuku, player de vídeo e WebView no dispositivo.

Para integrar as classes de teste ao Gradle sem adicionar dependências à build comum, execute na raiz com o SDK e as ferramentas de build configurados. O primeiro uso precisa baixar o framework Android instrumentado e as bibliotecas do Robolectric.

```sh
gradle -I tools/preview/android/init.gradle :app:testControlReleaseUnitTest --tests AndroidCheck
```
