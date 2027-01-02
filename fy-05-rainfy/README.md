# RainFy

| Поле | Значение |
|------|----------|
| **Имя** | RainFy |
| **Описание** | Дожди-события: монеты, кислота, сила, монстры и свои, с регионами, магазином и хуками на каждый момент |
| **Версия** | `fy-05` |
| **Автор** | tearsmilk |
| **Лицензия** | MIT |
| **Ядра** | Spigot, Paper, Purpur, Folia |
| **Minecraft** | 1.16.5 - 26.4 (Java 8+) |

## Как работает

Дождь объявляется, идёт отсчёт, потом он начинается в своей зоне и что-то делает с игроками под открытым небом. Погода, время суток и полоска сверху видны только тем, кто в зоне. Настоящая погода сервера не меняется, а у игрока всё возвращается, когда он вышел, вышел с сервера или дождь закончился.

- Падающие предметы, мобы и блоки появляются только около игроков под открытым небом. Есть лимит на игрока, на дождь и на сервер. При низком TPS новые не появляются.
- Они не сохраняются в мир, не ломают и не поджигают блоки, исчезают вместе с дождём. С мобов нет дропа, их нельзя стричь, приручить или поймать.
- Монета - не предмет: её нельзя подобрать в инвентарь, сложить в стак, засосать воронкой или продать. Подошёл - деньги на счёте, монеты нет. Работает и с полным инвентарём.
- От дождя спасает крыша. Если разрешено в файле дождя: шлем, зонт (`/rain umbrella`) или любой свой предмет.

<!-- rains:begin (таблица дождей из комплекта) -->
## Дожди из комплекта

| Файл | Редкость | Что происходит | От чего защита |
|------|----------|----------------|----------------|
| `coins` | обычная | монеты: подобрал - деньги на счёте | |
| `healing` | обычная | лечит и кормит, снимает яд, сердца лечат сразу | |
| `experience` | обычная | пузырьки опыта, за первое место ещё 300 | |
| `fish` | обычная | живая рыба, лягушки (1.19+), аксолотли (1.17+), улов с мелочами | |
| `acid` | редкая | жжёт и портит броню | крыша, шлем, зонт |
| `arrows` | редкая | стрелы, часть летит прямо в игрока, пучки стрел в награду | крыша, щит, зонт |
| `loot` | редкая | настоящие предметы по весам, от угля до алмазов | |
| `surprise` | редкая | каждые 12 секунд случайный эффект из списка | крыша, зонт |
| `moon` | редкая | прыжки как на Луне, мягкое приземление | |
| `strength` | эпическая | сила, в последнюю минуту вдвое больше | |
| `monsters` | эпическая | монстры без дропа, в середине вожак, награда убийце | крыша |
| `sparks` | эпическая | камни взрываются и поджигают игроков (не блоки), осколки стоят денег | крыша, зонт |
| `storm` | эпическая | молнии с предупреждением, скорость и спешка | крыша, зонт |
| `frost` | эпическая | снежки и лёд замораживают на месте | крыша, зонт; от холода и снежков ещё факел и кожаная броня |
| `curse` | мифическая | тьма, слабость, голод; обереги снимают и платят | крыша, зонт |
| `gifts` | мифическая | подарки: деньги, алмазы, зелья или неприятность | |
| `stars` | легендарная | звёзды с деньгами и опытом, звезда желаний, премии за три места | |
| `chaos` | легендарная | падает всё подряд, каждые 15 секунд новое событие | крыша, зонт |

Шансы редкостей задаются в `config.yml` (`rarity-chances`), внутри редкости решает `weight` дождя. Суммы наград, шансы, цены и тексты лежат в файле дождя и в `lang/rains_<язык>.yml`. Ненужный дождь: `enabled: false`.
<!-- rains:end -->

## Зоны

Где идёт дождь, пишется одинаково в командах, в `default-zone` и в `zones` дождя:

| Запись | Где |
|--------|-----|
| `global` | все миры, кроме `disabled-worlds` |
| `world:world` | один мир |
| `region:spawn` или `region:spawn,market` | регионы WorldGuard, в любом мире |
| `region:world/spawn` | регион в конкретном мире |
| `arena` | своя зона из `zones.yml` |

Своя зона без WorldGuard: встань в угол `/rain zone pos1`, в другой `/rain zone pos2`, потом `/rain zone cuboid arena Арена`. Высота: весь мир. Круг вокруг себя: `/rain zone radius arena 40 Арена`. Набор регионов под одним именем: `/rain zone region center spawn,market Центр`.

Одновременно могут идти несколько дождей в разных зонах. Если зоны пересекаются, на игрока действует один дождь: своя зона важнее региона, регион важнее мира, мир важнее `global`.

<!-- shop:begin (магазин, экономика, меню, команды и права, плейсхолдеры) -->
## Магазин

`/rain` открывает меню: у каждого дождя редкость, длительность, место, цена и сколько не хватает до покупки, а ещё что идёт сейчас, баланс и очередь. Купленный дождь встаёт в очередь и падает следующим: сначала объявление с именем покупателя, потом отсчёт.

- Деньги снимаются только вместе с местом в очереди. Очередь заполнена, превышен лимит или не прошла оплата: дождя нет и деньги на месте.
- Очередь лежит в `queue.yml` и переживает перезапуск и падение сервера. Дождь, который прервали перезапуск, сбой, `/rain reload` или другой плагин, возвращается в начало очереди.
- Админ убрал оплаченный заказ (`/rain queue remove`, `clear`) или остановил его до начала: деньги возвращаются. Экономика в этот момент недоступна: возврат записывается в `queue.yml` и повторяется каждую минуту. Если дождь уже шёл и его остановили командой, возврата нет.
- Цена, валюта и значок в файле дождя: `shop: {sell: true, price: 5000, currency: default, icon: GOLD_INGOT}`.
- Дождь начнётся, когда на сервере есть хоть один игрок, даже если покупатель вышел.
- Файл дождя или зону удалили, а заказ остался: он ждёт и не мешает другим, в `/rain queue` это видно, `/rain queue remove` вернёт деньги.
- Лимиты в `config.yml`: `queue.max`, `queue.gap`, `shop.max-per-player`, `shop.cooldown` (не меньше секунды, чтобы двойной клик не купил дважды).
- Вид меню в `shop.yml`: рамка, значки, слоты кнопок. Высота и ряды подбираются под число дождей сами, свои слоты тоже можно задать. Тексты в `lang/messages_<язык>.yml`: строк, которых нет в твоём файле, плагин берёт из комплекта.

**Куда упадёт.** По умолчанию в `default-zone`. Если у дождя есть свои `zones`, только в них. Чтобы покупатель выбирал место сам, перечисли места: `shop.zones: ["region:spawn", "arena"]`. Кнопка места в меню начнёт их переключать, в команде третье слово: `/rain buy coins arena`.

### Меню других плагинов

| Плагин | Что сделать |
|--------|-------------|
| DeluxeMenus | `/rain export deluxemenus`, файл из `export/` скопируй в `plugins/DeluxeMenus/gui_menus/`, добавь в `config.yml` DeluxeMenus, `/dm reload`. Открывается командой `/rainshop` |
| ChestCommands | `/rain export chestcommands`, файл в `plugins/ChestCommands/menu/` |
| EconomyShopGUI | `/rain export economyshopgui`, папки `sections` и `shops` скопируй в `plugins/EconomyShopGUI/`, `/sreload`. Не удаляй `economyshopgui.yml` в папке RainFy: по нему плагин узнаёт свои товары |
| любой другой | кнопка выполняет от игрока `rain buy <id>` или от консоли `rain buy <id> - <игрок>` |

Деньги всегда снимает RainFy. В самом меню цену снимать не надо. После смены цен сделай экспорт ещё раз (в DeluxeMenus цена обновляется сама, если стоит PlaceholderAPI).

## Экономика

`economy.provider`: `auto` (vault, cmi, playerpoints, своя: что найдётся первым) или строго одна из `vault`, `cmi`, `playerpoints`, `builtin`. У дождя может быть своя: `currency: playerpoints`, ею же платят монеты этого дождя. Если названной экономики нет, покупка отклоняется.

Своя экономика управляется через `/rain eco`.

Если игрок привязал лицензию в StartyFy и получил другой UUID, баланс и оплаченные заказы переходят вместе с ним.

## Nexo, Oraxen, ItemsAdder

- **Предметы:** `nexo:id`, `oraxen:id`, `itemsadder:папка:id` везде, где в настройках есть предмет: что падает, что выдаётся, зонт, значки меню.
- **Глифы:** `{glyph:имя}` в любом тексте.

## Команды и права

| Команда | Право |
|---------|-------|
| `/rain`, `/rain shop`, `/rain balance` | `rainfy.shop` (все) |
| `/rain buy <id> [зона]` | `rainfy.buy` (все) |
| `/rain list`, `/rain info` | `rainfy.list` (все) |
| `/rain shop <игрок>`, `/rain buy <id> <зона или -> <игрок>` | `rainfy.others` (op) |
| `/rain start <id или random> [зона или -] [время] [now]` | `rainfy.start` (op), `now` - без отсчёта |
| `/rain stop [зона, id или all]` | `rainfy.stop` (op) |
| `/rain queue [list, add <id> [зона или -], remove <место>, clear]` | `rainfy.queue` (op), `add` ставит бесплатно |
| `/rain zone <pos1, pos2, cuboid, radius, region, delete, list>` | `rainfy.zone` (op) |
| `/rain umbrella [игрок]` | `rainfy.umbrella` (op) |
| `/rain eco <give, take, set, balance> <игрок> [сумма]` | `rainfy.eco` (op) |
| `/rain export <deluxemenus, chestcommands, economyshopgui>` | `rainfy.export` (op) |
| `/rain reload` | `rainfy.reload` (op) |

`rainfy.admin` включает все команды, `rainfy.*` - то же самое. `rainfy.bypass`: дожди не трогают игрока, по умолчанию нет ни у кого. Алиасы: `/rainfy`, `/rfy`. Права работают через LuckPerms, PermissionsEx и любой другой плагин прав.

## PlaceholderAPI

| Плейсхолдер | Что показывает |
|-------------|----------------|
| `%rainfy_rain%` | дождь, под которым стоит игрок. Ещё `rain_id`, `rain_time`, `rain_zone`, `rain_players`, `rain_rarity`, `rain_buyer` |
| `%rainfy_now%` | любой дождь, который сейчас идёт на сервере. Те же окончания: `now_time`, `now_zone`... |
| `%rainfy_next%` | сколько до дождя по расписанию |
| `%rainfy_queue%`, `%rainfy_queue_next%`, `%rainfy_queue_place%` | сколько в очереди, кто следующий, место игрока |
| `%rainfy_score%`, `%rainfy_top_name_1%`, `%rainfy_top_score_1%` | очки игрока и топ текущего дождя |
| `%rainfy_balance%` | баланс |
| `%rainfy_name_<id>%`, `%rainfy_price_<id>%`, `%rainfy_canbuy_<id>%`, `%rainfy_active_<id>%` | имя, цена, хватает ли денег (yes/no), идёт ли сейчас (yes/no) |

Нет значения: `-`.
<!-- shop:end -->

## Свои эффекты

Один файл в `rains/` - один дождь. Скопируй любой, поменяй, `/rain reload`. Ошибки в файле плагин пишет в консоль с указанием места.

```yaml
name: "&dДождь удачи"
rarity: epic            # common, rare, epic, mythic, legendary
weight: 5               # 0 = сам не начинается
duration: 2m-4m
zones: ["region:spawn"] # пусто = default-zone
visual: {weather: rain, time: night, bossbar-color: PINK}

drops:
  rate: 1               # штук в секунду около каждого игрока
  radius: 9
  height: 14
  max-per-player: 10
  max: 100
  pickup-limit: 30      # сколько один игрок может подобрать за дождь, 0 = без лимита
  types:
    gift:
      type: item
      item: {item: CHEST, glint: true}
      name: "&dПодарок"
      weight: 1

triggers:
  on-drop-pickup:
    - {do: ["item DIAMOND 1-2", "xp 50", "message &cПусто!"], pick: 1}
  on-player-wet:
    every: 2s
    do:
      - "potion luck 1 5s"
      - "heal 1 | if health < 10 | chance 25"
```

### Моменты

| Ключ | Когда | Чей это момент |
|------|-------|----------------|
| `on-announce` | начался отсчёт | все в зоне |
| `on-start` | дождь начался | все под дождём |
| `on-second` | каждую секунду | все |
| `on-interval` | каждые `every` | все |
| `on-player-enter`, `on-player-leave` | вошёл в зону, вышел из неё или с сервера | игрок |
| `on-player-wet` | стоит под открытым небом без защиты, каждые `every` (по умолчанию 1s, точность 5 тиков) | игрок |
| `on-player-sheltered` | спрятался; с `every` повторяется, пока он в укрытии | игрок |
| `on-drop-spawn`, `on-drop-land` | предмет появился, упал | место предмета |
| `on-drop-pickup`, `on-drop-hit-player` | подобран, попал в игрока | игрок |
| `on-player-kill`, `on-player-death` | убил игрока (`{victim}`), погиб (`{killer}`) | игрок |
| `on-mob-kill` | убил моба (`{mob}`); только наши: `if rain-mob` | игрок |
| `on-phase` | прошло `at` процентов времени | все |
| `on-end` | дождь закончился (`{reason}`) | все |
| `on-top-player` | конец, игрок на месте `at` по очкам (`{place}`) | игрок |

Под ключом может быть просто список действий, блок `{every: 2s, do: [...]}` или список таких блоков с разным ритмом. У отдельного предмета есть свои списки: `on-spawn`, `on-land`, `on-pickup`, `on-hit`.

### Запись действия

```yaml
- "potion strength 2 10s | chance 50 | if permission rain.vip | to all"
- {do: potion, type: strength, level: 2, time: 10s, chance: 50, if: ["permission rain.vip"], else: ["message &cТолько для VIP"]}
- {do: ["heal 2", "feed 4"], pick: 1}       # группа; pick - сколько случайных выполнить
```

| Приписка | Что делает |
|----------|------------|
| `chance 25` | шанс в процентах |
| `if <условие>`, `if !<условие>` | можно несколько, нужны все |
| `to player`, `to all`, `to wet`, `to sheltered`, `to nearby 6` | кому: самому игроку, всем под дождём, стоящим под небом, укрывшимся, ближе 6 блоков |
| `delay 2s` | позже (если дождь ещё идёт) |
| `cooldown 10s` | не чаще, для каждого игрока отдельно |
| `limit 3` | не больше раз за дождь, для каждого игрока отдельно |

Без `to` действие получает игрок этого момента. Если у момента игрока нет (`on-second`, `on-phase`, `on-drop-land`...), действие для игрока получают все под дождём, действие с местом (звук, частицы, молния) срабатывает у предмета или у каждого игрока, а команда выполняется один раз. Группа без `to` в таком моменте тоже считается один раз.

### Действия

Аргументы идут по порядку или по имени: `potion strength 2 10s` = `potion strength time=10s level=2`. Числа: `5`, промежуток `2-6` или `{value}`. Текст с пробелами в кавычках. Время: `10s`, `5m`, `15t`, число без буквы = секунды.

| Действие | Аргументы | |
|----------|-----------|-|
| `potion` | `type level time` | ещё `particles=false`, `icon=false` |
| `clear-potion` | `type` или `all` | |
| `damage`, `heal`, `feed` | `amount` | 2 = одно сердце |
| `ignite`, `extinguish` | `time` | |
| `launch` | `up forward` | подбросить, `launch 1.2 0.5` |
| `wear` | `points slot` | прочность: `armor`, `head`, `chest`, `legs`, `feet`, `hand`, `off_hand` |
| `money` | `amount currency` | валюта дождя или указанная; после него доступно `{money}` |
| `points` | `amount` | PlayerPoints |
| `xp`, `score` | `amount` | опыт, очки в топ дождя |
| `item` | `item amount` | или `{do: item, item: {item: nexo:gem, name: "&bКамень", lore: [...]}}` |
| `message`, `actionbar`, `broadcast` | текст | |
| `title` | `"заголовок" "подзаголовок"` | ещё `in=10t stay=2s out=10t` |
| `command`, `player-command` | команда | от консоли, от игрока |
| `sound` | `key volume pitch` | ключ, не имя enum: `entity.blaze.shoot` |
| `particles` | `type count spread color` | ещё `speed=`, `up=` |
| `lightning` | | молния без урона и огня |
| `weather`, `time` | `rain/clear`, `day/night/число` | только этому игроку, потом вернётся |
| `remove-drop`, `stop` | | убрать предмет, закончить дождь |
| `freeze` | `time` | не может идти; проходит само, при выходе из зоны и в конце дождя |
| `random-potion` | `effects level time` | случайный из списка: `random-potion speed,haste 2 30s`; после него доступно `{effect}` |
| `spawn-mob` | `mob amount radius` | мобы у игрока или у места события, исчезнут с дождём; ещё `height=12` и всё, что умеет `type: mob` |
| `spawn-drop` | `type amount radius` | предмет из `drops.types` этого дождя; с `weight: 0` он падает только так |
| `teleport` | `random 10`, `up 10`, `spawn`, `drop`, `x y z мир` | `random` ищет безопасное место в зоне дождя, `drop` - место предмета |
| `explosion` | `damage radius push` | вид и урон только игрокам дождя под открытым небом; блоки, предметы и мобы целы |
<!-- actions:more -->

Длинная запись двух действий:

```yaml
- do: random-potion
  effects:                       # эффект уровень время "имя" weight=вес
    - 'speed 2 12s "скорость"'
    - 'darkness|blindness 1 5s "тьма" weight=0.5'
- {do: spawn-mob, mob: ZOMBIE, amount: 2, name: "&cСтраж", health: 40, glow: true, equipment: {head: IRON_HELMET}}
```

- **Веса в группе:** `{weight: 5, do: [...]}` или `"money 100 | weight 5"` внутри группы с `pick`. Без `weight` вес 1. Сначала выбирается строка, потом проверяются её `chance` и `if`.
- **Эффекты новых версий:** `potion darkness|blindness 1 5s` берёт первый эффект, который есть в этой версии игры.
- `spawn-mob` и `spawn-drop` работают только под открытым небом и считаются в лимит `max` дождя. В `on-drop-spawn` они выключены, чтобы предметы не плодились без конца.

### Условия

`permission <право>`, `world a,b`, `region a,b` (WorldGuard или своя зона), `zone a`, `health < 10`, `food`, `level`, `y`, `score`, `value`, `players`, `time-left` (сравнение: `==` `!=` `<` `<=` `>` `>=`), `placeholder %some_value% >= 5`, `chance 30`, `wet`, `sheltered`, `roof`, `umbrella` (прикрыт шлемом или зонтом), `helmet`, `holding umbrella` (или материал, `nexo:id`), `gamemode survival`, `sneaking`, `on-ground`, `drop gold`, `mob zombie`, `rain-mob`.

Ещё: `biome plains,desert`, `daytime night` (время мира, а не то, что показано игроку), `effect speed`, `money >= 1000`, `place <= 3` (место в топе дождя сейчас), `progress > 50` (процент времени дождя), `armor >= 2` или `armor >= 2 leather`, `in-water`, `burning`, `frozen`, `sprinting`.
<!-- conditions:more -->

### Подстановки

`{player}`, `{rain}`, `{rain_id}`, `{zone}`, `{value}`, `{drop}`, `{money}`, `{score}`, `{players}`, `{time_left}`, `{seconds_left}`, `{buyer}`, `{world}`, `{x}`, `{y}`, `{z}` и любые плейсхолдеры PlaceholderAPI. `{lang:ключ}` берёт текст из `lang/rains_<язык>.yml`.

### Что может падать

| `type` | Свои поля |
|--------|-----------|
| `item` | `item`, `keep: true` - игрок получает настоящий предмет, иначе он только запускает `on-drop-pickup` |
| `mob` | `mob`, `health`, `baby`, `target`, `burn`, `fall-damage`, `silent`, `loot`, `xp`, `interact`, `equipment: {head, chest, legs, feet, hand, offhand}` |
| `projectile` | `projectile: ARROW`, `SNOWBALL`, `SMALL_FIREBALL`..., `damage` |
| `block` | `block: MAGMA_BLOCK`, `damage`; блок никогда не ставится |
| `particle` | `particle`, `color`, `damage`; без сущности, самый лёгкий |

Общие: `weight`, `value` (число или промежуток), `name`, `glow`, `score`, `lifetime`, `fall-speed`. `optional: true` молча пропускает то, чего нет в старой версии игры. `aim: 15` - сколько процентов падает прямо на игрока, а не вокруг.

## Для разработчиков

Положи `RainFy.jar` в зависимости со scope `provided` и добавь `depend: [RainFy]` в свой `plugin.yml`.

```java
public final class MyPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        RainFyApi api = RainFyProvider.get();

        // "swap-hands", "swap-hands | chance 20" в файле дождя
        api.registerAction(this, "swap-hands", ActionKind.PLAYER, (context, args) -> {
            PlayerInventory inv = context.player().getInventory();
            ItemStack main = inv.getItemInMainHand();
            inv.setItemInMainHand(inv.getItemInOffHand());
            inv.setItemInOffHand(main);
        });

        // "heal 2 | if below 60"
        api.registerCondition(this, "below", (context, args) ->
                context.player() != null && context.player().getLocation().getY() < args.num(context, 0, "y", 64));

        // "effects: [combo]": код на весь дождь, видит каждый его момент
        api.registerEffect(this, "combo", (trigger, context) -> {
            if (trigger == Trigger.ON_DROP_PICKUP) {
                int combo = (Integer) context.rain().data().merge("combo-" + context.player().getUniqueId(), 1,
                        (a, b) -> (Integer) a + (Integer) b);
                if (combo % 10 == 0) {
                    context.rain().addScore(context.player().getUniqueId(), 5);
                }
            }
        });

        getServer().getPluginManager().registerEvents(this, this);
        api.start("coins", "global", 120, true)   // 120 секунд, с отсчётом
                .thenAccept(result -> getLogger().info("Rain: " + result));
    }

    @EventHandler
    public void onCoin(RainDropPickupEvent event) {
        if (event.getPlayer().hasPermission("my.double")) {
            event.getDrop().setValue(event.getDrop().value() * 2);
        }
    }
}
```

- **Порядок:** событие Bukkit, затем эффекты дождя, затем действия из файла. Отменённое событие останавливает остальное.
- **События** (`me.tearsmilk.rainfy.api.event`): `RainAnnounceEvent`*, `RainStartEvent`*, `RainSecondEvent`, `RainIntervalEvent`, `RainPlayerEnterEvent`*, `RainPlayerLeaveEvent`, `RainPlayerWetEvent`*, `RainPlayerShelteredEvent`, `RainDropSpawnEvent`*, `RainDropLandEvent`*, `RainDropPickupEvent`*, `RainDropHitPlayerEvent`*, `RainPlayerKillEvent`, `RainPlayerDeathEvent`, `RainMobKillEvent`, `RainPhaseEvent`, `RainEndEvent`, `RainTopPlayerEvent`. Со звёздочкой можно отменить. `RainIntervalEvent`, `RainPhaseEvent` и `RainTopPlayerEvent` приходят, только если в файле дождя есть `on-interval`, `on-phase` или `on-top-player`.
- **Потоки:** код вызывается в потоке, которому принадлежит игрок или предмет (на Folia это поток региона). `ActionKind.PLAYER` требует игрока, `PLACE` требует место, `SERVER` ничего не требует и должен сам переходить в нужный поток.
- **Регистрация** снимается сама, когда твой плагин выключается. Имена встроенных действий занять нельзя.

## Что проверено

Автотест на живых серверах с двумя ботами: Paper 1.16.5, 1.21.11, 26.4.1 и Folia 1.20.4, 26.3. Проверяются мир, здоровье, инвентарь и балансы, а не строки в логе.

- **Ядро:** зоны, личная погода, падение и подбор, крыша, шлем и зонт, все моменты и события, лимиты, перезагрузка, выход игрока. После дождя ничего не остаётся и блоки не меняются.
- **Дожди:** все 18 из комплекта, их награды, урон и защита.
- **Магазин и очередь:** быстрые повторные клики и команды, попытки вытащить предмет из меню, лимиты, два покупателя на одно место, возвраты, перезапуск с оплаченной очередью.
- **Аварийное завершение сервера посреди дождя:** Paper 1.16.5, 1.21.11 и Folia 26.3. С оплаченным дождём в очереди: Paper 1.21.11.
- **С другими плагинами:** WorldGuard на Paper 1.21.11 и Folia 26.3; Vault, PlayerPoints, PlaceholderAPI, DeluxeMenus, EconomyShopGUI на Paper 1.21.11.

На 26.x боты заходили клиентом 1.21.11 через ViaVersion.

Не проверено вживую: Spigot и Purpur, CMI, ChestCommands, Nexo, Oraxen, ItemsAdder, много игроков сразу и вид в обычном клиенте.

## Сборка

`mvn package`, готовый файл: `target/RainFy.jar`.
