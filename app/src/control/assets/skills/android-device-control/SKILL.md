---
name: android-device-control
description: Operate the Android screen in Codex Mobile. Use for opening apps, inspecting screenshots, tapping, entering text, and verifying visible results on an authorized device.
---

# Controle do Android

Use as ferramentas que esta conversa realmente oferece. Examine o esquema ativo antes de chamar uma ação nova; chats antigos podem ter uma lista diferente. Use a sessão de controle autorizada e respeite as confirmações exigidas pelo app.

## Abrir e observar

- Tente `open_app` com o pacote exato. Se falhar e o Shizuku estiver conectado, confirme qual pacote instalado corresponde ao app, resolva a atividade de launcher com o gerenciador de pacotes do Android e abra o componente confirmado. Não chute a atividade nem abra outro app pelo nome parecido.
- Depois de abrir, tocar ou mudar o foco, dê tempo para a transição terminar. Se a primeira captura ainda mostrar o estado anterior, observe de novo após uma pausa curta. Se houver `watch_region`, use uma área estável e espera limitada quando houver uma mudança visual bem definida.
- Uma captura bem-sucedida só vale como evidência visual se a imagem chegou de fato. Se aparecer apenas Base64 truncado, tente outra captura com saída menor, quando disponível. Não invente o conteúdo nem use o código de saída como prova do que apareceu.

## Tocar e digitar

- Para toque e rolagem visíveis, prefira `device_control` com `tap`, `long_press` ou `swipe`. Em conversas antigas, use o encaminhamento `codex-device:` se a ferramenta direta estiver ausente. Comandos `input tap` e `input swipe` do shell não passam pelo indicador do app.

- Use `speak` para dizer no balão o que está tentando fazer antes de um gesto ou de uma sequência, por exemplo “Tentando pular…”. Atualize a frase ao mudar de objetivo ou ao corrigir uma tentativa. Prefira frases curtas no idioma da conversa e nunca inclua texto privado ou segredos.

- Use coordenadas da tela física. Se o recorte começa em `(x, y)`, mede `w × h` e chegou como `ow × oh`, converta o ponto `(u, v)` da imagem para `(x + u*w/ow, y + v*h/oh)`. Meça na área da imagem, descontando margens da prévia. Confirme a orientação e mire no centro do alvo.
- Um rótulo de voz ao lado do compositor não prova que só existe entrada por voz. Toque no campo, espere e confirme foco ou teclado antes de inserir texto. Use `insert_text` para preservar acentos e Unicode. Se a ação não existir, use o teclado visível ou, para texto compatível e de escopo claro, o `input text` via Shizuku com argumentos corretamente escapados. Confira o texto no campo antes de enviar.

## Quando esperar uma mudança na região

- Para segurar um bloco e conferir rachaduras, use `press` com `x,y,duration` em milissegundos. Tire uma captura leve durante a pressão e chame `release` assim que o resultado visual for suficiente. O toque tem limite automático de 15 segundos. Não inicie outro gesto enquanto ele estiver pressionado.
- Agrupe uma ação, uma pausa e uma observação em `sequence`. Exemplo: `steps: [{action: "long_press", x: 120, y: 420, duration: 2000}, {action: "wait", delayMs: 300}, {action: "screenshot", maxEdge: 720}]`. Use `watch_region` como etapa quando quiser que a próxima ação só ocorra depois de uma mudança. Para ler texto pequeno, faça a captura detalhada em uma chamada separada.

- Use `screenshot` com `maxEdge: 720` para localizar botões e acompanhar movimento. Para texto pequeno, informe `x,y,width,height` do recorte e preserve a resolução nativa omitindo `maxEdge`. Use as dimensões e a origem retornadas para converter pontos. Se a orientação mudar, descarte as coordenadas antigas.
- Em jogos, use `multitouch` para combinar dedos. Por exemplo, programe um dedo no controle de direção por 2000 ms e um toque no botão de pulo com `startMs: 500` e `duration: 80`. Use `x2,y2` para arrastar a câmera com outro dedo. Não dispare outro gesto em paralelo: o Android pode cancelar o anterior.
- Para acompanhar um gesto longo, use `frameAtMs: [500, 1300]` no mesmo multitoque. Confira as imagens ao receber o resultado. Se o objetivo depender do que aparecer, faça uma tentativa curta, examine os quadros e só então decida se deve repetir ou esperar uma mudança de região.

- Use `watch_region` quando a próxima ação depende de uma mudança visível e localizada que pode demorar. Escolha a menor área estável, uma quantidade de pixels que ignore pequenas oscilações e um prazo. Evite relógios, cursores piscando e animações decorativas.
- Após iniciar uma instalação, monitore a área do status ou do botão que aparece ao terminar. Uma mudança em pixels é um sinal para conferir o estado, não uma prova de que a instalação concluiu.
- Após abrir um chat, monitore a área onde o compositor deve aparecer se a tela ainda estiver carregando. Se a interface se move bastante, espere brevemente e tire uma nova captura inteira.
- Para voltar a observar após uma transição, use `capture: true` e, por exemplo, `delayMs: 500`. Se a imagem precisar mostrar outras áreas para a decisão seguinte, capture a tela inteira após o aviso.

## Concluir

- Em jogos, verifique cada mudança de tela. Após tocar na miniatura de uma experiência no Roblox, procure a página ou o botão Jogar. Se a lista continuar visível depois de estabilizar, confira o alvo e tente novamente uma vez. Se a busca não aceitar texto, confirme o foco e tente o teclado disponível. Use um item de Recentes só depois de confirmar que corresponde à experiência pedida.
- Depois de tocar em Jogar, espere aparecerem os controles da partida antes de tentar andar ou pular. Para uma tarefa que pede movimento, pulo, mensagem e saída, verifique cada resultado visível separadamente. Se a entrada falhar, identifique em qual tela ficou e relate somente o que conseguiu verificar.

- Confira app, destinatário ou conversa e conteúdo antes de enviar. Se Zyon99Error pediu explicitamente para enviar a mensagem naquele destino, o pedido já autoriza o envio. Se pediu só um rascunho, deixe no campo. Se destino ou conteúdo estiver ambíguo, esclareça antes de enviar.
- Após enviar, procure a mensagem no histórico ou outro sinal inequívoco. Se o resultado estiver incerto, verifique antes de tentar novamente para evitar duplicatas.
- Em caso de falha recuperável, tente a alternativa adequada e verifique o resultado. Se faltar autorização, imagem utilizável ou uma forma compatível de interagir, informe a etapa exata que ficou bloqueada.
