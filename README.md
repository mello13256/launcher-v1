# Hexa — launcher Android de colmeias hexagonais

**Site e download:** https://mello13256.github.io/launcher-v1/ (pasta `docs/`, publicada pelo GitHub Pages).
Link direto para a última versão: https://github.com/mello13256/launcher-v1/releases/latest/download/hexa.apk

Launcher pessoal para Android construído em torno de unidades hexagonais. Cada colmeia abre uma
aplicação com um toque. Combinações de colmeias, a pesquisa instantânea e um widget de música
expansível dão acesso direto a qualquer aplicação instalada.

Kotlin · Jetpack Compose · APIs nativas (`LauncherApps`, `MediaSessionManager`/`MediaController`,
`RoleManager`). Não precisa de root, contas, servidores nem Internet.

## Estrutura

```
core/   Kotlin puro (sem Android), com todos os testes unitários
  model/     configuração serializável (colmeias, colmeia central, combinações, definições)
  layout/    disposições hexagonais, ajuste ao ecrã, hit-testing, reorganização
  combo/     motor de combinações (toques com intervalo, ordem, deslizar), validação
  search/    índice de pesquisa em memória, ranking por uso, pesquisa de combinações
  persist/   escrita atómica e debounced da configuração
  music/     modelo do widget de música
  metrics/   medições de latência (ring buffers)
  home/      estado das camadas do ecrã inicial (pesquisa / música / edição)
app/    aplicação Android
  apps/      índice de apps via LauncherApps (todos os perfis), cache de ícones, atalhos de apps
  launch/    execução de ações (startMainActivity, startShortcut, URIs) com medição
  media/     MusicController (MediaSession) + NotificationListenerService vazio
  images/    imagens personalizadas copiadas/reduzidas para armazenamento privado
  ui/home    ecrã inicial: campo de colmeias, pesquisa, colmeia de música, modo de edição
  ui/edit    editor de colmeia, seletor de ações, editor de combinações, cores
  ui/settings definições avançadas, medições, cópia de segurança
```

## Funcionalidades

- **Colmeias livres** numa grelha hexagonal: cada colmeia pode ir para qualquer casa do ecrã, sozinha
  ou em grupo. Adicionar (até 60) e apagar colmeias, juntá-las num bloco, aumentar e diminuir o
  tamanho (50–180 %). Cada colmeia tem a sua ação de toque e de toque longo (app, atalho de app,
  endereço/URI, combinação, ações do launcher), cor, opacidade, estilo (ícone, imagem, imagem +
  ícone, só cor), imagem com recorte, tamanho do ícone, contorno e nome opcional.
- **Modo de edição** (toque longo no fundo, ou *Definições → Colmeias*): arrastar para mover;
  "Selecionar" escolhe várias colmeias para as mover juntas, juntar, apagar ou "Mudar em massa"
  (cor, opacidade, tamanho, estilo, contorno, nomes). Animações curtas, desligáveis.
- **Toque vs. toque longo**: o tempo de pressão é configurável (400–1500 ms, 600 ms por omissão)
  e nunca é inferior ao do sistema. Por omissão, um toque longo numa colmeia sem ação própria
  conta como toque: não abre o editor (evita entradas acidentais em modo de edição, observadas
  em telemóveis Xiaomi).
- **Widgets Android** por cima das colmeias, com fundo de vidro desfocado (blur), mover,
  redimensionar e remover em modo de edição.
- **Bloqueio por padrão** (opcional, desligado por omissão): uma sequência de toques em colmeias,
  repetições incluídas (um toque duplo conta como dois toques na mesma colmeia). Guardado como
  hash SHA-256 com sal; após 5 erros, esperas crescentes.
- **13 jogos nas colmeias** (*Definições → Jogos*): Memória, Sequência, Caça à colmeia, Por ordem,
  Abelhas e vespas, A diferente, Luzes, Reflexo, Soma 10, Ao contrário, Inundação, Conta certa e
  Padrão. No fim: tentar de novo, voltar à lista de jogos ou sair.
- **As colmeias nunca se sobrepõem**: quando uma colmeia cresce, as vizinhas afastam-se (o espaço
  que ela ocupa na grelha cresce com ela).
- **Mão livre** (*Definições → Colmeias*): sem casas fixas; uma colmeia largada perto de outra
  encaixa-se nela. **Grupos**: selecionar várias colmeias e "Agrupar" para as mover sempre juntas.
- **70 símbolos** para pôr nas colmeias (estilo "Símbolo" no editor), dos Material Icons (Apache 2.0).
- **Apoie-me**: separador com a chave Pix do autor (conta brasileira).
- **Predefinições**: guardar o aspeto atual e voltar a ele; cada predefinição é um hexágono.
- **Barra de pesquisa** opcional: em baixo, em cima ou em qualquer altura (arrastar em modo de
  edição), visível, semi-invisível ou invisível.
- **Atualizações** a partir da app (*Definições → Sistema → Verificar atualizações*): descarrega
  o APK da última versão publicada no GitHub e instala-o pelo instalador do Android.
- **Definições** divididas em separadores hexagonais na parte de baixo do ecrã.
- **Combinações**: duas a seis colmeias, com ordem relevante ou não, repetições permitidas (toque
  duplo). Introduzem-se por toques dentro do intervalo configurável (100–1000 ms, com controlo
  deslizante e valor em ms) ou **a deslizar o dedo pelas colmeias**, sem qualquer espera.
  Combinações ambíguas (os mesmos toques a corresponder a duas) são rejeitadas. Prefixos de
  combinações mais longas são avisados.
- **Pesquisa universal**: índice em memória, normalização de acentos e maiúsculas, prefixos,
  palavras, iniciais ("ytm" → YouTube Music), subsequência, ranking por uso, resultados
  incrementais, Enter abre o primeiro resultado, combinações relevantes por baixo dos resultados.
- **Widget de música** (em desenvolvimento, desligado por omissão): pequena colmeia num canto que se transforma (hexágono → retângulo) no
  widget com capa, faixa, artista, estado, progresso (com seek quando suportado) e controlos.
  Sem acesso a notificações, os controlos funcionam por media keys.
- **Persistência**: um único JSON, escrito de forma atómica e com debounce, nunca na thread
  principal, e apenas quando há alterações. Ficheiro corrompido fica em quarentena. Exportar e
  importar disponíveis nas definições. Cópias de segurança da versão 1 (colmeias por posição)
  são convertidas automaticamente para a grelha livre ao importar.
- **Apps desinstaladas**: a colmeia mantém o aspeto e mostra um aviso ao tocar. Se a app voltar a ser instalada, a colmeia volta a funcionar.

## Como funciona a temporização (decisão de arquitetura)

Uma colmeia que **não pode iniciar** nenhuma combinação abre a sua app **imediatamente** ao
levantar o dedo (ou ao pressionar, com "Disparo imediato" ativo). Só as colmeias que podem
começar uma combinação esperam o intervalo configurado. Uma combinação que não pode crescer
dispara no último toque, sem esperar. A janela é medida a partir do tempo do evento de toque.
A espera é feita com uma coroutine, por isso nunca bloqueia a interface. Quando uma combinação é
reconhecida, a abertura pendente da colmeia individual é cancelada, e um toque que não pode
continuar a sequência invalida-a, sem abrir nada. Quem não quiser esperas nenhumas escolhe
"Só deslizar".

## Desempenho e medições

- Todas as colmeias são desenhadas num único `Canvas`, com paths pré-calculados. Toques, arrastos
  e realces apenas invalidam o desenho, sem recomposição.
- Os gestos são resolvidos por hit-testing hexagonal. Abrir uma app é uma chamada síncrona a
  `LauncherApps.startMainActivity` a partir do handler de toque, sem saltos de thread.
- A pesquisa corre em memória, de forma síncrona e incremental (5000 apps ≈ 2,6 ms por consulta a
  frio, medido no teste JVM `staysFastWithManyApps`, nesta máquina de desenvolvimento).
- Disco, ícones e imagens são tratados em `Dispatchers.IO`. A cache LRU de ícones é limitada em
  bytes e a de imagens é reduzida ao importar.
- Os listeners de música só existem entre `onStart` e `onStop`. O launcher não tem nenhum serviço
  próprio a correr.
- Perfil base (`baseline-prof.txt`) e ProfileInstaller.

O launcher mede (em *Definições → Desempenho*, com média/p50/p95/máximo): toque → reconhecimento,
processamento do reconhecimento, reconhecimento de combinações, pedido de abertura → comando
enviado ao Android, toque → comando enviado, processamento da pesquisa, abrir pesquisa →
selecionar, última tecla → selecionar, carregamento do índice e da configuração, e memória (PSS e
heap). O tempo de arranque da app aberta depende do Android e da própria app; o launcher mede até
ao envio do pedido ao sistema.

## Compilar e testar

Requisitos: JDK 17+, Android SDK (plataforma 35) e acesso ao Google Maven.

```bash
./gradlew :core:test                 # testes do núcleo (JVM puro)
./gradlew :app:testDebugUnitTest     # testes Robolectric (ecrã inicial, definições, música)
./gradlew :app:assembleRelease       # APK otimizado (assinado com a chave de debug local)
./gradlew :app:assembleDebug         # APK de debug (id com.hexa.launcher.debug)
```

Só o núcleo, sem Android SDK: `./gradlew -Phexa.coreOnly=true :core:test`.

O workflow `.github/workflows/android.yml` corre os testes e gera os APKs em cada push. Os APKs
ficam disponíveis como artefacto `hexa-launcher-apks` e no ramo `apks`. Em cada push para o ramo
principal é publicada uma *release* do GitHub (`v2.0.<n>`), que é o que o botão de atualização
da app procura.

### Assinatura

O APK de release é assinado com a chave guardada nos segredos do repositório (`HEXA_KEYSTORE` em
base64, `HEXA_KEYSTORE_PASSWORD`, `HEXA_KEY_ALIAS`, `HEXA_KEY_PASSWORD`). Sem esses segredos usa a
chave de debug. Todas as versões têm de ser assinadas com a mesma chave para o Android aceitar a
atualização; guarde uma cópia da keystore fora do GitHub.

Impressão digital SHA-256 do certificado de release (para confirmar que um APK é oficial, com
`apksigner verify --print-certs`):

```
D9:BA:55:A0:92:06:A3:26:0C:23:26:1C:1F:00:F4:EB:D0:BE:72:E7:C9:8D:EC:3E:D8:05:83:DC:F4:95:6D:0B
```

## Instalar no telemóvel

1. Instalar o APK (`adb install -r app-release.apk`, ou abrir o ficheiro no telemóvel e permitir a
   instalação de origem desconhecida). Para medir desempenho usar o **release**: os builds de
   debug do Compose são bastante mais lentos.
2. Carregar em Início e escolher **Hexa**, ou em *Definições do Hexa → Definir como ecrã inicial*
   (diálogo de função "Página inicial" no Android 10+).
3. No primeiro arranque, as colmeias são preenchidas com as apps predefinidas (câmara ao centro,
   telefone, mensagens, navegador...). Toque longo no fundo → modo de edição.
4. Para ver a faixa no widget de música: *Definições → Widget de música → Permitir acesso*
   (acesso a notificações; o Hexa não lê notificações, usa-o apenas para a sessão de música).

As versões antigas (1.x) do CI eram assinadas com uma chave de debug diferente em cada execução.
Para passar para a versão 2: *Definições → Cópia de segurança → Exportar*, desinstalar o Hexa
antigo, instalar o novo e importar a cópia. A partir daí as atualizações instalam-se por cima.

## Limitações conhecidas

- Atalhos de aplicações (ex.: "Nova mensagem") só podem ser listados e abertos quando o Hexa é o
  launcher predefinido. É uma regra do Android (`hasShortcutHostPermission`).
- A informação da faixa exige acesso a notificações (regra de `getActiveSessions`). Sem esse
  acesso, só os botões funcionam.
- No Android 13+ o Android geralmente não deixa ler o papel de parede do sistema: aí o vidro dos
  widgets fica translúcido e tingido em vez de desfocado. Com uma imagem de fundo do Hexa o blur
  é real.
- As pastas e o arrastar de atalhos pedidos por apps (`ACTION_CONFIRM_PIN_SHORTCUT`) não estão
  implementados.
- Esquecer o padrão de bloqueio: limpar os dados do Hexa nas definições do Android (as
  colmeias voltam às predefinidas; importar uma cópia de segurança repõe-nas).
- A cópia de segurança JSON não inclui as imagens personalizadas.

## Licença

Software proprietário. Copyright (c) 2026 Miguel Ososki Barbosa. Todos os direitos reservados.
Ver [LICENSE](LICENSE): o código está visível, mas não pode ser copiado, modificado nem
distribuído sem autorização escrita do autor.
