# ATKAFK Muse

Versão do Muse do [atkafk](https://github.com/deeghaw/atkafk), o mod de
autoplay do Rodrigo Marafon (deeghaw) para Minecraft com Fabric.
Licença MIT, crédito ao projeto original — o código de reflexo
(navegação, scanner de terreno, combate, arco anti-creeper) é dele;
esta versão adiciona um **cérebro por estados**, uma **ponte para um
estrategista externo** e correções de segurança.

O personagem explora, caça monstros, foge de creeper atirando de arco,
come sozinho, recua quando está machucado e volta para a base quando
os recursos acabam. Pensado para pausas de live: o mod cuida do reflexo
em tempo real; um humano, script ou IA pode mandar a missão de alto
nível por JSON, sem controlar tecla por tecla.

## Requisitos

- Minecraft 26.3
- Fabric Loader 0.19.5+
- Fabric API 0.165.0+26.3+
- Java 25+

## Uso

1. Coloque o JAR em `mods/` e entre no mundo.
2. Pressione **J** para ligar/desligar o autoplay. Ele **nasce
   desligado**; a posição onde você ligar vira a "base" padrão.
3. Para desligar na emergência, aperte **J** de novo — todas as teclas
   são soltas.

## Cérebro por estados

A decisão saiu das condicionais soltas do tick e virou uma política
pura e testável (`brain/SurvivalPolicy`), que escolhe um estado a
partir de vida, fome, saturação, comida, flechas, ameaças e missão:

| Estado | Quando |
|---|---|
| `ESCAPE` | Creeper colado, vida crítica com ameaça perto, ou cercado machucado |
| `RECOVER` | Machucado sem ameaça colada: para, come e espera a vida voltar |
| `EAT` | Fome/vida pedem comida e nada está colado para interromper |
| `COMBAT` | Ameaça perto: defesa própria, mesmo em missão pacífica |
| `HUNT` | Caça ativa, com raio conforme os recursos (48 saudável, 20 cuidadoso, 8 só defesa) |
| `EXPLORE` | Exploração com coleira: longe demais da base, volta |
| `RETURN_BASE` | Recursos críticos, missão de voltar, ou coleira estourada |
| `IDLE` | Parado (missão pediu, ou já chegou na base) |

Comida é escolhida da hotbar por nutrição + saturação, evitando carne
podre/olho de aranha e itens especiais (maçã dourada, fruta do coro),
salvo em emergência.

## Creeper: fugir reto e atirar de verdade

Decisão pura em `brain/CreeperPolicy` (correção de 2026-12-15; antes o
creeper só era detectado até 10 blocos e o tiro só começava aos 9,5 —
janela de meio bloco, então ele só fugia, em zig-zag):

- Com arco + flechas e vida ok, ele **caça** o creeper: detecta até
  **20 blocos**, **aproxima** até a faixa de tiro confortável
  (**10–14 blocos**), para, mira e atira repetindo até matar. A faixa
  tem histerese (já atirando, continua entre 7 e 15,5 blocos) e
  atravessa o cooldown entre flechas, sem alternar estados a cada
  tick. (Correção da v2.0.2: antes, longe demais ele só fugia —
  a safezone ultrapassava o range de tiro e nem o creeper
  perseguia, nem o bot atirava.)
- Se o creeper fechar para menos de 7 blocos, **recuo curto** em
  direção travada só até voltar à faixa — não fuga pra longe.
  Sem linha de tiro na faixa, aproxima para contornar o obstáculo.
- Missão pacífica (`IDLE`/`RETURN_BASE`) não caça creeper longe:
  só se defende se ele entrar na faixa.
- Sem arco/flechas ou com vida baixa: **fuga em direção travada**
  por ~1,5s com sprint — nada de zig-zag. Se o creeper colar (≤3
  blocos) sem arco, bate uma vez e escapa.
- Estado do cérebro (ESCAPE/RECOVER/EAT) não bloqueia o tiro.
- **Dois ou mais creepers** (v2.0.4; antes ele só ficava no modo
  fuga): o cliente enxerga todos, **trava num alvo** até ele morrer,
  sair de vista/nível ou outro ficar iminente/claramente mais perto,
  e faz **kiting** — puxa o arco recuando, solta a flecha e sprinta
  na direção travada para reabrir a faixa, derrubando um e depois o
  outro. Se estiverem em **lados opostos**, anda de lado para
  alinhar os dois do mesmo lado antes de atirar. Fuga de verdade só
  com creeper iminente, cercado sem rota de recuo, vida baixa ou sem
  arco/flechas.

## Prioridades de combate

Decisão pura em `brain/CombatPriorityPolicy` (correção de
2026-12-15: o bot ficava tão focado nos creepers que deixava outros
monstros atacarem enquanto atirava de arco):

1. **Creeper iminente** (menos de 3,5 blocos ou já inchando/aceso):
   fuga passa na frente de tudo.
2. **Defesa corpo a corpo**: monstro não-creeper dentro de 5 blocos
   (6 se você acabou de tomar dano) interrompe o arco — cancela o
   draw, troca para a arma e defende. Depois volta ao creeper.
3. **Creeper** na faixa de tiro, sem ninguém colado: atira.
4. **Caça** comum.

E alvo só vale se estiver **no mesmo nível** (no máximo 1 bloco de
diferença de altura) e **visível**: atrás de parede ou em cima do
morro/no fundo do buraco é ignorado, na seleção e na manutenção —
perdeu a linha de visão por mais de ~0,5s, solta o alvo sem
blacklist. Única exceção de parede: mob já colado dentro do alcance
de ataque continua sendo defendido mesmo sem LOS perfeita, porque
ele já está batendo.

## Exploração com destino (sem girar no lugar)

Decisão pura em `brain/ExplorePolicy` (correção de 2026-12-15:
sem alvos por perto, ele ficava girando no mesmo local — a
exploração antiga era só uma direção aleatória girada sem destino
nem memória, e contra parede/água o rumo recalculava todo tick):

- Sem alvo válido por perto, escolhe um **waypoint a 40–80
  blocos** e **anda até lá com sprint**, câmera no rumo do
  movimento, pulando degrau quando precisa. Chegou, expirou
  (~60s) ou travou sem progresso por ~4s: waypoint novo, evitando
  a direção que acabou de travar.
- **Memória de células visitadas** (grade 16x16 na sessão):
  prefere rumo e caminho pouco visitados, em vez de andar em
  círculo pelo mesmo terreno.
- Waypoints respeitam a **coleira de 96 blocos** da base/missão;
  perto da borda, prefere voltar para dentro; fora dela, o
  waypoint é o caminho de volta.
- Segurança: o desvio de terreno continua valendo no caminho
  (nada de lava/fogo nem queda alta à frente), waypoint em cima
  de lava é rejeitado, e caindo na água ele **nada em direção ao
  waypoint/margem** em vez de boiar girando.
- Alvo válido que aparecer (mesmo nível, visível) interrompe a
  exploração e entra em caça/combate normalmente.

## Descarte de inúteis

Sem ameaça por perto, sem comer e sem arco puxado, o bot joga fora do
inventário, uma pilha a cada 2s: **carne podre, linha/teia, olho de
aranha (inclusive fermentado) e ossos**. Farinha de osso fica (serve
para farm). Em emergência, a última comida — mesmo podre — não é
descartada. Desligável com `-Dautomine.dropJunk=false` nos argumentos
da JVM.

## Ponte do estrategista (JSON)

A cada ~20 ticks o cliente escreve `config/automine-state.json`:

```json
{
  "x": 120.5, "y": 64.0, "z": -340.0,
  "health": 18.0, "maxHealth": 20.0,
  "food": 16, "saturation": 4.5,
  "arrows": 23, "foodItems": 5,
  "threatCount": 1, "nearestThreatDist": 11.2,
  "state": "HUNT",
  "mission": "HUNT",
  "distanceToBase": 42.0,
  "creeperCount": 2, "nearestCreeperDist": 6.3,
  "lockedTargetDist": 11.0, "lockedTargetId": 42,
  "creeperAction": "KITE",
  "exploreWaypointDist": 54.2,
  "exploreWaypointDx": 38.0, "exploreWaypointDz": -38.0,
  "visitedCells": 17,
  "stuckTicks": 0, "stuckEvents": 3,
  "exploreNoProgressTicks": -1
}
```

Os campos depois de `distanceToBase` são telemetria (v2.0.6, só
leitura, sem mudar comportamento): creepers detectados e distância
do mais perto/do alvo travado (`-1` = nenhum), ação anti-creeper
vigente, waypoint de exploração ativo (distância e `dx`/`dz`;
`-1`/`null` sem waypoint), células visitadas na sessão e contadores
de travamento (`exploreNoProgressTicks` só vale explorando; `-1`
fora disso). Painel antigo ignora os campos novos.

E relê a missão opcional de `config/automine-mission.json`:

```json
{ "goal": "HUNT" }
{ "goal": "EXPLORE" }
{ "goal": "RETURN_BASE", "baseX": 120.5, "baseZ": -340.0 }
{ "goal": "IDLE" }
```

Sem arquivo (ou com JSON inválido), roda no automático. A missão manda
no objetivo, mas **não cancela a sobrevivência**: vida baixa com ameaça
perto continua sendo fuga, mesmo com missão de caçar. Leitura/escrita
rodam fora da thread do jogo.

### Painel do Estrategista

Em `painel/` há um painel em Python sem dependências para usar a ponte
sem editar JSON na mão: dois cliques em `painel/ABRIR-PAINEL.bat` (ou
`python painel/painel_estrategista.py`). Ele localiza o
`.minecraft/config`, mostra o estado ao vivo, manda missão com um
comando (`caca`, `explora`, `volta`, `parado`, `auto`) e grava a
caixa-preta da sessão, gerando um relatório `.md` ao sair com tempo por
estado, vida mínima, danos, alertas e onde morreu. Detalhes em
`painel/LEIA-ME.txt`.

## Segurança (diferenças para o original)

- Autoplay **não nasce ligado**, nem no cliente nem no servidor.
- O modo idle do servidor vem **desligado**. Para ligar,
  explicitamente: `-Dautomine.serverIdle=true` nos argumentos da JVM.
  Mesmo ligado, ele **não spawna mob nenhum** e o loot extra é **só
  comida** (carne cozida, frango cozido, pão ou batata assada) —
  nada de ferro/ouro/diamante, osso, teia, pólvora ou carne podre.
  Os drops naturais do jogo continuam sendo do jogo. Em servidor com
  outras pessoas isso afeta todo mundo — use só no seu mundo/servidor.
- Removido o uso de `player.setScore()` como canal de sincronização.
- Em servidor de terceiros, automação pode violar as regras do
  servidor. Use em mundo local ou servidor seu.

## Compilação e testes

```bash
./gradlew build   # JAR em build/libs/
./gradlew test    # testes das políticas puras (JUnit 5)
```

No Windows, use `gradlew.bat`. Requer JDK 25.

## Estrutura

```
src/main/java/com/automine/AutoMineMod/
├── AutoMineMod.java          (inicialização; servidor idle atrás de flag)
├── AutoPlayManager.java      (idle do servidor, desligado por padrão)
├── brain/
│   ├── BrainState.java       (estados do cérebro)
│   ├── CombatPriorityPolicy.java (defesa x creeper x caça, decisão pura)
│   ├── CreeperPolicy.java    (atirar/fugir/cutucar, decisão pura)
│   ├── JunkPolicy.java       (inúteis descartáveis, decisão pura)
│   ├── MissionGoal.java      (objetivo do estrategista)
│   └── SurvivalPolicy.java   (decisão pura, testável sem o jogo)
└── navigation/               (scanner de terreno, mira, câmera — original)
src/client/java/com/automine/AutoMineMod/client/
├── AutoMineModClient.java    (tecla J)
├── ClientAutoPlayManager.java (reflexos + integração do cérebro)
└── StrategistBridge.java     (ponte JSON estado/missão)
src/test/java/.../brain/SurvivalPolicyTest.java
```

O mod id continua `automine` e os pacotes foram mantidos, para não
quebrar compatibilidade desnecessariamente.

## Licença

MIT. Projeto original: [deeghaw/atkafk](https://github.com/deeghaw/atkafk)
(Rodrigo Marafon). Esta versão: Muse, a pedido do Rodrigo.
