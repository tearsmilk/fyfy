# BossFy

| Поле | Значение |
|------|----------|
| **Имя** | BossFy |
| **Описание** | Боссы на аренах: расписание, ядра призыва, фазы и умения, награды по нанесённому урону, магазин и меню |
| **Версия** | `fy-09` |
| **Автор** | tearsmilk |
| **Лицензия** | MIT |
| **Ядра** | Spigot, Paper, Purpur, Folia |
| **Minecraft** | 1.16.5 - 26.4 (Java 8+) |

## Как работает

1. Приходит время (или игрок ставит ядро на алтарь). В чат уходит объявление, по нему можно щёлкнуть и попасть на арену.
2. После отсчёта на арене появляется босс. Сверху полоска со здоровьем и фазой, над инвентарём твоя доля урона.
3. Здоровья у босса тем больше, чем больше бойцов. Сильные удары видны заранее: отметка на земле, частицы, звук. От каждого можно уйти.
4. Босс убит: в чат выходит итог с местами и процентами, награда делится по урону.
5. Немного времени на сбор, потом оставшихся переносит на выход.

Одна арена - один бой. Арен может быть сколько угодно, бои на них идут одновременно.

## Боссы

56 боссов, 7 тем по 8, 44 вида умений.

| Тема | Боссы |
|---|---|
| Стихии | Пепельный Кузнец, Хозяйка Приливов, Ледяная Вещунья, Вестник Грозы, Спящий Утёс, Болотный Споровик, Искра-Плясунья, Сумеречная Призма |
| Звери | Колючий Секач, Вожак Полуночи, Шёлковая Вдова, Барханный Рытник, Тиран Поднебесья, Топяной Обжора, Витой Панцирник, Царица Роя |
| Нежить | Могильный Маршал, Костяной Хормейстер, Чумная Сиделка, Утопший Звонарь, Безликая Плакальщица, Жнец Чужих Лет, Ключник Склепа, Бледный Скакун |
| Дуэлянты | Алый Фехтовальщик, Луноликая Дама, Тихий Клинок, Страж Обета, Цепной Плясун, Лучница Рассвета, Судья Монет, Мастер Двух Стоек |
| Механизмы | Бригадир Лесопилки, Регент Часов, Ходячий Порох, Медный Шпиль, Сердце Магнита, Портовый Кран, Ремонтный Рой, Перегретый Котёл |
| Титаны | Корень Мира, Пепельный Исполин, Левиафан Бездны, Пожиратель Звёзд, Царь-Солнце, Глухой Колосс, Сердце Горы, Король Всех Арен |
| Пираты | Капитан Абордажа, Якорный Боцман, Пороховой Юнга, Призрачная Фигура, Заклинатель Кракена, Сундук-Обманщик, Проклятый Штурман, Ведьма-Канонирша |

## Быстрый старт

```
/boss arena build main        готовая арена вокруг тебя, местность сохраняется
/boss arena exit main         встань там, куда переносить после боя
/boss altar set               посмотри на блок, он станет алтарём
/boss npc create keeper       хранитель ядер на твоём месте
/boss start                   первый босс прямо сейчас
```

Своя арена вместо готовой: `/boss arena wand`, два угла топориком, встать в центр, `/boss arena create main`, потом по точкам входа `/boss arena entry main`.

`/boss arena remove` возвращает местность под построенной ареной.

Когда арена строится или убирается, игроков и животных на этом месте ставит рядом на свободную землю, без урона. Кто вышел с сервера там, где потом появились блоки, при входе тоже окажется снаружи.

## Награды

Урон считается честно: лишний урон последнего удара не засчитывается никому, а когда босс лечится, доли всех уменьшаются одинаково. Стрелы, зелья и питомцы считаются хозяину.

- Доля меньше `rewards.min-percent` (3%): награды нет.
- **Деньги** из общего котла делятся по урону.
- **Случайная добыча**: число попыток тоже делится по урону, каждая выбирает предмет по весу.
- **Каждому** участнику, **за места** и **за последний удар** - отдельные списки.

Что именно выпадает: `rewards.yml` (общее и по темам) и `loot` у босса в `bosses.yml`. Пример:

```yaml
loot:
  money: {pool: 2000, per-fighter: 800, max: 20000}
  items:
    rolls: 6
    per-fighter: 2
    list:
      - {item: DIAMOND, weight: 20, amount: "1-3"}
      - {item: "nexo:boss_shard", weight: 5}
      - {item: DIAMOND_SWORD, weight: 2, name: "&cКлинок", enchants: {sharpness: 5}}
  everyone:
    - {command: "crate give {player} boss 1", chance: 20, label: "&dКлюч от кейса"}
  top:
    1: [{item: "saved:trophy", broadcast: true}]
  last-hit: [{money: 500}]
```

Чего у босса нет, берётся из его темы, потом из `default`. Предмет со всеми данными другого плагина: возьми в руку, `/boss item save trophy`, в награде пиши `saved:trophy`.

### Ничего не теряется

Не поместилось в инвентарь, игрок вышел или погиб - награда ждёт в `/boss rewards`. Всё, что плагин должен игрокам, сначала пишется в `rewards.log` и только потом выдаётся. После падения сервера:

- предметы: плагин помнит выданное в данных самого игрока, они сохраняются вместе с инвентарём, поэтому второй раз не выдаст и не потеряет;
- деньги: до выплаты записывается баланс, по нему после падения видно, дошла ли она;
- команда из награды, во время которой сервер упал, второй раз не выполняется: она пишется в консоль, проверь её руками.

`rewards.log` не правь и не удаляй.

## Ядра

Ядро - предмет, который призывает босса. Бывает для одного босса, для темы (любой босс из неё) и случайное. Покупают в `/boss` или `/boss buy`, админ выдаёт `/boss core give`.

Ядром нажимают на алтарь или на хранителя ядер. Оно уходит из рук сразу, но тратится только в тот момент, когда босс появился. Не появился (бой остановили, арену выключили, сервер перезапустили или он упал) - ядро возвращается.

Ставь алтарь подальше от точки спавна мира: там действует защита самого сервера (`spawn-protection` в `server.properties`, по умолчанию 16 блоков), и нажатия игроков без op не срабатывают.

Арена занята: призыв встаёт в очередь (`queue.max-size`). Алтарь или NPC можно привязать к одной арене: `/boss altar set main`.

Хранитель: любой моб, `/boss npc create <айди> [моб] [арена]`. Он неуязвим, не сохраняется в мир и ставится заново сам, поэтому копий не бывает. NPC из Citizens: `/boss npc link <номер>`.

За призванного босса денег выпадает не больше `cores.max-money-percent` (80%) цены ядра, чтобы компания из многих бойцов не зарабатывала на покупке ядер. На предметы ограничения нет.

Цены: `core` у босса в `bosses.yml`, остальное в разделе `cores` в `config.yml`. У каждого ядра может быть своя валюта.

## Меню

`/boss` открывает главное меню: идущий бой, боссы по темам с умениями, добычей и рекордами, ядра, лучшие игроки, награды. Вид предметов в `menus.yml`, тексты в файле языка, раздел `gui`.

**Своё меню:**
- `/boss export deluxemenus` и `/boss export chestcommands` создают готовые файлы магазина ядер: общий и по одному на тему.
- В любом другом меню кнопка выполняет от игрока `boss buy <ядро>` или от консоли `boss buy <ядро> <игрок>`. Деньги спишет BossFy, в меню цену снимать не надо. Ядра тем пишутся `theme:elements` или `theme_elements`.
- Меню-картинка для Nexo, Oraxen, ItemsAdder: глиф в названии (`gui.main.title`), рамка `none` в `menus.yml`.

## Свой босс

Скопируй любой блок в `bosses.yml`, поменяй айди и выполни `/boss reload`. Ошибки покажет консоль, с местом в файле и подсказкой. Босс с ошибкой не ломает остальных.

```yaml
bosses:
  ice_baron:
    theme: elements
    name: "<gradient:#D7F5FF:#5AA9E6>&lЛедяной Барон</gradient>"
    description: ["Бьёт по земле льдом."]
    icon: BLUE_ICE
    entity: "STRAY"              # или "НОВЫЙ_МОБ|СТАРЫЙ_МОБ"
    size: 1.5                    # работает с 1.20.5, раньше размер обычный
    color: "#7FD0FF"
    health: {base: 500, per-fighter: 250, max: 20000}
    armor: 8
    speed: 0.3
    attack: {damage: 7, reach: 2.8, cooldown: 1.2, knockback: 0.4}
    equipment: {hand: DIAMOND_SWORD glow, head: "LEATHER_HELMET #BFE9FF"}
    texts: {spawn: "{boss}&7: &fХолодно?", death: "{boss}&7: &fТепло..."}
    weight: 10                   # как часто приходит по расписанию, 0 = только ядром и командой
    core: {price: 6000, currency: default}
    phases:
      - at: 100
        name: "Мороз"
        bar: blue
        abilities:
          - {type: slam, cooldown: 7, radius: 5, warn: 1.5, damage: 12}
      - at: 50
        name: "Метель"
        speed: 1.2
        abilities:
          - {type: volley, cooldown: 6, shots: 6, damage: 5}
```

Время в секундах, расстояния в блоках. Опечатку в названии настройки плагин заметит и подскажет место.

**Босс, кроме примера:** `baby`, `glowing`, `silent`, `toughness`, `knockback-resistance` (0-1), `movement` (`walk`, `hover`, `static`) и `hover-height`, `bar-style` (`solid`, `segmented_6`, `_10`, `_12`, `_20`), `time-limit`, `sounds` и `texts` (`spawn`, `death`, `leave`, у звуков ещё `hurt` и `attack`), `equipment` (`hand`, `off-hand`, `head`, `chest`, `legs`, `feet`), `attack.vanilla` (обычные удары моба), `loot`.

**Фаза:** `at` (с какого процента здоровья), `name`, `say`, `sound`, `bar` (цвет полоски), `speed` и `damage` (множители), `immune` (неуязвим в начале), `pause` (отдых между умениями), `abilities`.

**Внешний вид, `looks`:** `aura` (частицы: `shape` cloud, ring, helix, wings, steps), `orbit` (блоки или предметы по кругу), `part` (блок или предмет на теле).

**Общее для всех умений:** `cooldown`, `first-delay`, `weight`, `min-range`, `max-range`, `min-players`, `target` (`nearest`, `farthest`, `random`, `top`, `weakest`), `on-enter`, `say`.

Где есть `damage` (кроме `guards`), можно добавить `push`, `effect`, `effect-time`, `effect-level`, `fire`. `warn` - сколько виден сигнал перед ударом, `exposed` - во сколько раз больнее бить оглушённого босса, `stun` - сколько он оглушён.

<details><summary>Все умения и их настройки</summary>

| `type` | Что делает | Настройки и обычные значения |
|---|---|---|
| `slam` | Удар по земле: уйди из отметки | `shape` circle/ring/cone/line, `at` boss/target, `radius` 5, `inner` 0, `width` 3, `angle` 90, `warn` 1.5, `damage` 10, `push` 0.8 |
| `combo` | Серия ударов: запомни порядок | `steps`: список ударов, у каждого `shape` cone, `radius` 5, `angle` 120, `turn` 0, `warn` 0.7, `dash` 0, `aim` true, `damage` 9, `push` 0.4 |
| `rain` | Обстрел: двигайся между отметками | `count` 12, `every` 0.25, `warn` 1.1, `radius` 2, `spread` 5, `at` players/arena, `damage` 8, `push` 0.5, `block`, `item`, `scale` 1 |
| `tiles` | Шахматный пол: шагни на другой цвет | `size` 4, `rounds` 3, `warn` 1.6, `radius` 18, `block`, `damage` 11 |
| `safe` | Пожар: успей в зелёный круг | `count` 2, `radius` 3, `warn` 3.5, `spread` 14, `damage` 18 |
| `burden` | Общая ноша: встаньте в круг вместе | `radius` 3.5, `warn` 3, `damage` 24, `title` |
| `wave` | Волна: перепрыгни или встань в разрыв | `radius` 14, `speed` 0.5, `height` 0.45, `count` 1, `every` 1, `warn` 1, `gaps` 0, `gap-angle` 40, `damage` 9, `push` 0.6 |
| `curtain` | Стена: пробеги в проём | `count` 1, `every` 2.5, `warn` 1.5, `speed` 0.35, `gap` 4, `gaps` 2, `low` false, `damage` 11, `push` 0.8 |
| `charge` | Таран: уйди с полосы, о стену он оглушит себя | `length` 14, `width` 2.5, `speed` 0.9, `warn` 1, `times` 1, `stun` 0, `exposed` 1.5, `damage` 12, `push` 1.2 |
| `leap` | Прыжок: уйди с места падения | `times` 1, `warn` 1.2, `radius` 4, `damage` 13, `push` 1 |
| `blink` | Удар из-за спины: обернись и шагни в сторону | `times` 1, `warn` 0.8, `behind` 2.5, `shape` cone, `radius` 4.5, `angle` 110, `damage` 11, `push` 0.6 |
| `burrow` | Подкоп: беги от следа | `time` 3, `warn` 0.9, `times` 1, `speed` 0.3, `radius` 3.5, `damage` 13, `push` 1.2 |
| `swap` | Обмен местами: сразу отбегай | `warn` 1, `fuse` 1, `radius` 4, `damage` 13, `push` 0.8 |
| `frenzy` | Бешенство: бьёт чаще, но и сам уязвим | `time` 6, `every` 1.3, `warn` 0.5, `speed` 1.5, `taken` 130, `shape` cone, `radius` 4, `angle` 100, `damage` 8, `push` 0.5 |
| `trail` | Горящий след: оставь себе путь | `time` 8, `stay` 6, `every` 0.7, `radius` 1.4, `speed` 1.25, `block`, `damage` 4 |
| `volley` | Залп: не беги по прямой | `shots` 5, `every` 0.3, `warn` 1, `spread` 4, `speed` 0.9, `gravity` 0, `size` 0.4, `homing` 0, `life` 3, `damage` 5, `push` 0.2 |
| `spiral` | Спираль: иди между рядами | `arms` 3, `shots` 30, `every` 0.2, `warn` 1, `turn` 13, `speed` 0.35, `size` 0.3, `life` 2.5, `waver` false, `damage` 6, `push` 0.3 |
| `beam` | Луч: спрячься за блок или обгони его | `beams` 1, `length` 16, `width` 1, `turn` 50, `mode` spin/follow, `low` false, `warn` 1.2, `time` 4, `every` 0.5, `damage` 7, `push` 0.3 |
| `disc` | Диск: он вернётся | `count` 1, `angle` 30, `distance` 14, `speed` 0.7, `size` 1, `warn` 0.9, `damage` 9, `push` 0.4, `block`, `item` IRON_AXE, `scale` 1.4 |
| `arc` | Цепная молния: держитесь порознь | `warn` 1.6, `range` 9, `jump` 5, `jumps` 6, `grow` 25, `damage` 9 |
| `turrets` | Турели: сломай их | `entity` END_CRYSTAL, `name`, `count` 2, `health` 20, `time` 14, `every` 1.8, `speed` 0.6, `range` 20, `damage` 5, `push` 0.2 |
| `pools` | Лужи: уводи их к краю | `count` 3, `warn` 1.3, `time` 10, `every` 0.7, `radius` 2.5, `at` players/arena, `spread` 14, `block`, `damage` 4 |
| `mines` | Мины: смотри под ноги | `count` 8, `arm` 1.5, `time` 15, `fuse` 0.4, `spread` 14, `trigger` 1.2, `radius` 2.5, `chain` false, `damage` 10, `push` 0.9, `block` TNT, `item`, `scale` 0.5 |
| `saws` | Пилы: следи за стенами | `count` 3, `time` 10, `warn` 1, `speed` 0.4, `radius` 1, `damage` 8, `push` 0.7, `block` STONECUTTER, `item`, `scale` 1.4 |
| `rampart` | Заслон: найди проход | `shape` ring/cross/pillars/arc, `warn` 0.8, `time` 10, `height` 3, `count` 5, `radius` 8, `opening` 3, `block` COBBLESTONE |
| `glare` | Взгляд: спрячься за столб | `warn` 4, `cover` 4, `stay` 1.5, `block` OBSIDIAN, `range` 60, `damage` 20 |
| `guards` | Стража: сначала убей её | `entity` ZOMBIE, `name`, `count` 3, `health` 20, `damage` 3, `warn` 1, `shield` false, `hand` |
| `bombers` | Подрывники: убей их по дороге | `entity` SILVERFISH, `name`, `count` 4, `health` 8, `warn` 0.8, `fuse` 0.8, `time` 15, `radius` 3, `speed` 0.3, `damage` 10, `push` 0.8 |
| `clones` | Двойники: найди настоящего | `count` 4, `time` 10, `radius` 3, `health` 1, `stun` 2, `exposed` 1.5, `damage` 9, `push` 0.8 |
| `pylons` | Опоры: пока стоят, он неуязвим | `entity` END_CRYSTAL, `name`, `count` 3, `health` 25, `time` 20, `heal` 0, `stun` 4, `exposed` 1.5, `min-distance` 5, `max-distance` 12, `damage` 15, `push` 0.5 |
| `totem` | Тотем: сломай, он лечит босса | `entity` END_CRYSTAL, `name`, `count` 1, `health` 30, `heal` 0.8, `time` 15, `max-distance` 12 |
| `motes` | Огоньки: перехвати, они его лечат | `count` 6, `every` 0.8, `speed` 0.16, `heal` 2, `cure` 0, `damage` 2, `block` GLOWSTONE, `item`, `scale` 0.4 |
| `bulwark` | Щит: обойди сзади | `warn` 0.8, `time` 7, `angle` 170, `turn` 45, `back-damage` 1.3, `push` 0.6 |
| `plating` | Броня: каждый удар сбивает пластину | `plates` 8, `taken` 10, `only` all/melee/ranged, `time` 30, `stun` 3, `exposed` 1.5 |
| `mirror` | Зеркало: не бей, вернётся тебе | `against` all/melee/ranged, `warn` 1, `time` 4, `share` 60, `max` 12, `taken` 20 |
| `parry` | Стойка: подожди с ударом | `warn` 0.7, `time` 2.5, `answer` 0.6, `stun` 2.5, `exposed` 1.8, `melee-only` false, `shape` cone, `radius` 4.5, `angle` 120, `damage` 13, `push` 0.7 |
| `channel` | Накопление силы: сбейте уроном | `time` 8, `need` 6, `stun` 4, `exposed` 1.5, `heal` 0, `damage` 20, `push` 0.6, `title` |
| `pull` | Притяжение: беги против него | `mode` in/out/aside, `time` 3, `radius` 20, `strength` 0.35, `blast-radius`, `damage` 13, `push` 1 |
| `cage` | Клетка: сломай замок | `time` 6, `warn` 1, `health` 25, `block` IRON_BARS, `lock` END_CRYSTAL, `name`, `damage` 14 |
| `tether` | Цепь: следи за её длиной | `mode` leash/drain, `warn` 1, `time` 7, `length` 6 или 12, `heal` 100, `damage` 7 или 4 |
| `bond` | Связь: держитесь вместе или порознь | `mode` near/far, `time` 5, `distance` 10 или 4, `pairs` 3, `damage` 13, `push` 0.4, `title` |
| `brand` | Клеймо: унеси его от других | `count` 1, `time` 4, `radius` 4.5, `self` 30, `stun` 2, `exposed` 1.4, `damage` 14, `push` 0.9, `title` |
| `hush` | Тишина: замри или двигайся | `mode` still/dance, `warn` 1.6, `time` 2.5, `every` 0.6, `damage` 7, `title` |
| `gaze` | Взор: отвернись | `warn` 2.5, `angle` 130, `range` 40, `damage` 12, `title` |

Пример: `{type: combo, cooldown: 8, steps: [{turn: -60, warn: 0.8}, {turn: 60}, {shape: circle, radius: 4}]}`

</details>

## Экономика

`economy.provider`: `auto` (vault, cmi, playerpoints, своя: что найдётся первым) или строго одна из `vault`, `cmi`, `playerpoints`, `builtin`. Своя пополняется наградами и командой `/boss eco`. Если названная экономика не установлена, покупка отклоняется, а денежная награда остаётся ждать.

Если игрок привязал лицензию в StartyFy и получил другой UUID, баланс, статистика и неполученные награды переходят вместе с ним.

## Защита

- На арене нельзя строить, ломать, лить воду, взрывать и двигать блоки. Всё, что умения боссов меняют в блоках, возвращается, в том числе после падения сервера.
- PvP на арене по умолчанию выключен. Включить для всех: `arena.pvp: true` в `config.yml`, для одной: `/boss arena pvp <айди> <allow|deny|default>`.
- Босса нельзя увести, запереть, посадить в лодку, взять на поводок или убить лавой. Урон из места, куда он не достаёт, не засчитывается.
- Алтарь нельзя сломать, взорвать или сдвинуть.
- **Арена в регионе WorldGuard.** Появление босса и удары по нему работают, даже если регион их запрещает. Удары босса по игрокам и PvP решает регион: закрыто там, значит закрыто и на арене. Разрешить только на арене: `player-damage` и `pvp` в `protection.override-other-plugins`. С `player-damage: true` не спасает и режим бога других плагинов.

## Команды и права

| Команда | Право |
|---------|-------|
| `/boss`, `/boss menu [shop, bosses]` | `bossfy.use` (все) |
| `/boss info`, `list`, `top [kills, wins, damage]`, `help` | `bossfy.use` |
| `/boss rewards [take]` | `bossfy.use` |
| `/boss join [арена]`, `/boss leave` | `bossfy.join` (все) |
| `/boss buy <ядро>` | `bossfy.buy` (все) |
| `/boss buy <ядро> <игрок>` | `bossfy.admin` (op) |
| `/boss start [босс, random] [арена] [секунды]`, `/boss stop [арена]` | `bossfy.admin` |
| `/boss arena ...`: `wand`, `pos1`, `pos2`, `create`, `build`, `boss`, `entry`, `clearentries`, `exit`, `pvp`, `bosses`, `enable`, `disable`, `info`, `tp`, `list`, `remove` | `bossfy.admin` |
| `/boss core give <игрок> <ядро> [сколько]` | `bossfy.admin` |
| `/boss altar set [арена]`, `remove`, `list` | `bossfy.admin` |
| `/boss npc create, move, name, remove, link, unlink, list` | `bossfy.admin` |
| `/boss item save, get, remove <имя>`, `list` | `bossfy.admin` |
| `/boss eco <give, take, set, balance> <игрок> [сумма]` | `bossfy.admin` |
| `/boss export <меню>`, `/boss reload` | `bossfy.admin` |

`bossfy.*` включает всё. Работает с LuckPerms, PEX и любым другим плагином прав. Другие названия команды: `command-aliases` в `config.yml`.

## PlaceholderAPI

| Плейсхолдер | Что |
|-------------|-----|
| `%bossfy_next%`, `next_seconds` | до следующего по расписанию |
| `%bossfy_state%`, `state_<арена>` | коротко, что происходит |
| `%bossfy_running%`, `running_<арена>`, `queue` | идёт ли бой (yes/no), сколько в очереди |
| `%bossfy_boss%`, `arena`, `phase`, `phases`, `health`, `max`, `percent`, `time`, `players`, `summoner` | про бой, можно с ареной: `boss_<арена>` |
| `%bossfy_share%`, `place`, `damage` | доля, место и урон игрока в этом бою |
| `%bossfy_kills%`, `wins`, `lasthits`, `total` | победы, первые места, последние удары, весь урон |
| `%bossfy_top_kills_1_name%`, `top_kills_1` | место в списке: `kills`, `wins`, `damage` |
| `%bossfy_rewards%`, `balance` | сколько наград ждёт, баланс |
| `%bossfy_price_<ядро>%`, `core_<ядро>` | цена и название ядра |

## Для разработчиков

`BossFyApi` (`fights()`, `fight(arena)`, `isOurs(entity)`, `start(boss, arena)`) и события `BossSpawnEvent`, `BossPhaseEvent`, `BossFightEndEvent` в пакете `me.tearsmilk.bossfy.api`. На Folia события приходят в потоке арены.

## Nexo, Oraxen, ItemsAdder, цвета

- **Предметы:** `nexo:id`, `oraxen:id`, `itemsadder:pack:id` в наградах, иконках, экипировке боссов и в `menus.yml`.
- **Глифы:** `{glyph:имя}` в любом тексте.
- **Цвета:** `&a`, `&#RRGGBB`, `<#RRGGBB>`, `<red>`, `<bold>`, `<gradient:#FF0000:#00FF00>текст</gradient>`, `<rainbow>текст</rainbow>`.

## Файлы

`config.yml` настройки, `bosses.yml` боссы, `rewards.yml` награды, `menus.yml` вид меню, `messages_*.yml` тексты. Плагин ведёт сам: `arenas.yml`, `places.yml` (алтари и NPC), `items.yml` (сохранённые предметы), `stats.yml`, `balances.yml`, `rewards.log`.

Новая версия сама добавляет новых боссов в `bosses.yml` и `rewards.yml`. Файл без правок заменяется целиком. В файл с правками дописывается только новое, твои настройки и комментарии остаются, прежний файл лежит рядом с `before-update` в названии. Удалишь новых боссов - обратно они не вернутся. Убираешь всю тему - убери её строку и из `rewards.yml`, иначе плагин напомнит об этом в консоли.

<!-- tested:begin -->
## Проверено

Готовый файл запускался на шести серверах с двумя игроками-ботами. В таблице пройденные проверки, непройденных нет.

| Сервер | Бой, арена, урон, меню | Движение босса | Сбои и обходы |
|---|---|---|---|
| Paper 1.16.5 | 85 | 69 | 39 |
| Paper 1.20.4 | 85 | 69 | 39 |
| Paper 1.21.11 | 85 | 69 | 39 |
| Paper 26.4.1 | 85 | 69 | 39 |
| Folia 1.20.4 | 85 | 69 | 38 |
| Folia 26.3 | 85 | 69 | 38 |

- **Сбои и обходы:** перезапуск и убитый процесс посреди боя, мир выгружен во время боя (на Paper), выход и возврат, мирная сложность, сорок боёв на дальних аренах, где никого нет.
- **Нагрузка:** два боя сразу, по 16 стражей в каждом. Сервер держит 20 тиков в секунду на всех шести.

На сборках незадолго до готовой, эти части с тех пор не менялись:

- **Награды и ядра:** Paper 1.16.5, 1.21.11 и Folia 26.3. Процесс сервера убивали в момент выплаты, покупки и призыва: каждая награда выдана ровно один раз, ядро и деньги не пропали и не удвоились. Команды из наград, которые выполнялись в этот самый миг, плагин не повторяет и пишет о них в консоль.
- **Способности:** все 44 способности и 48 боссов первых шести тем на Paper 1.16.5, 1.21.11 и Folia 26.3.
- **Пираты:** все восемь, каждый приём каждой фазы, награда и меню, на Paper 1.21.11 и Folia 26.3. Там же обновление файлов прежней версии, с правками и без.
- **Первый запуск:** путь владельца с нуля на Folia 26.3 с восемью игроками: арена, алтарь, NPC, покупка ядра, семь боёв, снос арены. После каждого боя блоки те же, что были.

**С другими плагинами**, Paper 1.21.11, 67 проверок:

- DeluxeMenus: все 7 выгруженных меню открываются, вид иконок сохраняется, покупка щелчком списывает верную сумму и выдаёт ядро
- PlaceholderAPI: значения без боя, во время боя и после победы
- LuckPerms: каждое право включается и выключается отдельно
- WorldGuard: арена в регионе, где запрещены PvP, мобы и их урон

После этого PvP на аренах по умолчанию выключили. Бои, PvP и обновление старого `config.yml` проверены заново на Paper 1.16.5, 1.21.11 и Folia 26.3. На остальных серверах числа от сборки до этой правки.

**Не проверено вживую:** Spigot и Purpur, живые игроки, загрузка файлов самим ChestCommands, Citizens, CMI, Nexo, Oraxen, ItemsAdder.
<!-- tested:end -->

## Особенности

- Босс не переживает перезапуск: бой, который шёл, не продолжается, и потраченное на него ядро не возвращается.
- Если сама экономика сервера теряет последние секунды при падении, вместе с ними может пропасть и только что выплаченное. Со своей экономикой такого нет.
- Spigot не умеет грузить чанки в фоне, поэтому перед боем возможна короткая заминка. На Paper, Purpur и Folia её нет.

## Сборка

`mvn package`, готовый файл: `target/BossFy.jar`.
