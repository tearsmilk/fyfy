# TotemsFy

| Поле | Значение |
|------|----------|
| **Имя** | TotemsFy |
| **Описание** | 26 тотемов с зарядами и уникальными способностями, магазин, свои предметы и ресурспак |
| **Версия** | `fy-02` |
| **Автор** | tearsmilk |
| **Лицензия** | MIT |
| **Ядра** | Spigot, Paper, Purpur, Folia |
| **Minecraft** | 1.16.5 - 26.4 (Java 8+) |

## Как работает

Держишь тотем в руке, получаешь смертельный урон: тотем спасает, запускает свою способность и теряет один заряд. Пока заряды есть, он остаётся в руке, счётчик виден в описании.

- Обычные ванильные тотемы работают как раньше и не тратятся, если первым сработал тотем плагина.
- Способности бьют через обычное событие урона, поэтому PvP-флаги WorldGuard и других плагинов соблюдаются сами.
- Взрыв и молнии не ломают блоки. Призванные мобы исчезают по таймеру, без дропа, и не бьют хозяина.

## Тотемы

| | id | Тотем | Что делает | Заряды |
|-|----|-------|------------|:--:|
| ![](src/main/resources/pack/assets/totemsfy/textures/item/spring.png) | `spring` | Тотем Родника | Полностью восстанавливает здоровье и сытость | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/wave.png) | `wave` | Тотем Волны | Отбрасывает всех врагов вокруг | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/blessing.png) | `blessing` | Тотем Благословения | 5 секунд полной неуязвимости | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/detonation.png) | `detonation` | Тотем Детонации | Взрыв на месте срабатывания. Хозяину и блокам не вредит | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/power.png) | `power` | Тотем Силы | Даёт силу, скорость и прыгучесть | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/storm.png) | `storm` | Тотем Грозы | Бьёт молнией по врагам рядом | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/frost.png) | `frost` | Тотем Мороза | Сковывает врагов холодом на 6 секунд | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/phoenix.png) | `phoenix` | Тотем Феникса | Поджигает врагов кольцом огня. Защищает тебя от огня | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/singularity.png) | `singularity` | Тотем Сингулярности | Стягивает врагов к тебе и ослепляет | 2 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/ender.png) | `ender` | Тотем Края | Переносит в случайное место рядом | 4 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/hearth.png) | `hearth` | Тотем Очага | Возвращает домой, к кровати. Нет кровати: на точку спавна мира | 2 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/wind.png) | `wind` | Тотем Ветра | Подбрасывает вверх и плавно опускает | 4 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/vampire.png) | `vampire` | Тотем Вампира | Вытягивает жизнь из врагов рядом | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/pack.png) | `pack` | Тотем Стаи | Призывает трёх волков на 25 секунд | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/guardian.png) | `guardian` | Тотем Стража | Призывает железного голема на 20 секунд | 2 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/ghost.png) | `ghost` | Тотем Призрака | Полная невидимость на 6 секунд. Скрывает даже броню и предметы | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/mirror.png) | `mirror` | Тотем Подмены | Меняет тебя местами с нападавшим | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/retribution.png) | `retribution` | Тотем Возмездия | 10 секунд возвращает 60% урона обидчику | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/smith.png) | `smith` | Тотем Кузнеца | Чинит надетую броню на 50% | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/gravity.png) | `gravity` | Тотем Невесомости | Поднимает врагов в воздух на 4 секунды | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/plague.png) | `plague` | Тотем Чумы | Отравляет и иссушает врагов рядом | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/time.png) | `time` | Тотем Времени | Отматывает тебя на 8 секунд назад | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/void.png) | `void` | Тотем Бездны | Спасает даже от падения в бездну. Возвращает на последнюю твёрдую землю | 2 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/luck.png) | `luck` | Тотем Удачи | С шансом 40% заряд не тратится. Даёт 150 опыта | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/archer.png) | `archer` | Тотем Лучника | Выпускает кольцо из 20 стрел | 3 |
| ![](src/main/resources/pack/assets/totemsfy/textures/item/darkness.png) | `darkness` | Тотем Мрака | Ослепляет врагов, тебе даёт скорость | 3 |

Все они описаны в `totems.yml`. Новый тотем собирается там же из готовых способностей (их около 30, список в шапке файла), код трогать не нужно.

## Магазин

- **Встроенный:** `/totems`. Внешний вид в `shop.yml`, тексты в файле языка.
- **DeluxeMenus:** `/totems export deluxemenus` создаёт готовое меню с ценами. Скопируй файл в `plugins/DeluxeMenus/gui_menus/`, добавь его в `config.yml` DeluxeMenus и выполни `/dm reload`.
- **ChestCommands:** `/totems export chestcommands`, файл положи в `plugins/ChestCommands/menu/`.
- **Любое другое меню:** кнопка выполняет от игрока `totems buy <id> [кол-во]` или от консоли `totems buy <id> <кол-во> <игрок>`. Деньги спишет сам TotemsFy, в меню цену снимать не надо.

## Экономика

`economy.provider`: `auto` (vault, cmi, playerpoints, своя: что найдётся первым) или строго одна из `vault`, `cmi`, `playerpoints`, `builtin`. У каждого тотема может быть своя валюта: `shop: {price: 50, currency: playerpoints}`. Если названная экономика не установлена, покупка отклоняется: бесплатно ничего не выдаётся.

Своя экономика начисляет монеты за убийство монстров и управляется через `/totems eco`.

Если игрок привязал лицензию в StartyFy и получил другой UUID, баланс переходит вместе с ним.

## Nexo, Oraxen, ItemsAdder

- **Предмет:** `item: nexo:my_totem`, `oraxen:my_totem` или `itemsadder:pack:my_totem` в `totems.yml`. Модель остаётся от предмета, имя, описание и заряды добавляет TotemsFy. Подойдёт любой материал, не только тотем бессмертия.
- **Глифы:** `{glyph:имя}` в любом тексте.

## Ресурспак (необязательно)

Без пака всё работает на обычных тотемах. С паком у каждого тотема своя текстура.

- `/totems pack` собирает `plugins/TotemsFy/pack/TotemsFy.zip`: его можно раздавать отдельно.
- `/totems pack install` кладёт пак в Nexo (`external_packs`), Oraxen или ItemsAdder. Потом перезагрузи пак в самом плагине.

### Экранный эффект и core-шейдеры

`screen-effect.mode` в `config.yml`:

| Режим | Что будет | Клиент |
|-------|-----------|--------|
| `off` | ничего (по умолчанию) | |
| `glyph` | цветная виньетка глифом | 1.16.5+ |
| `shader` | лучи и кольцо на весь экран, core-шейдер из комплекта | 1.20.2 - 26.4 |

После смены режима собери пак заново. Свой шейдер привязывается к любому тотему:

```yaml
screen-effect:
  glyph: "{glyph:my_effect}"  # глиф, который покажет плагин
  color: "#FE0301"            # цвет-метка, по которой его узнает твой шейдер
  channel: title              # title | subtitle | actionbar
```

Если в твоём паке уже есть свой `rendertype_text` / `text`, шейдеры придётся объединить вручную: Minecraft берёт только один файл.

## Цвета

`&a`, `&#RRGGBB`, `<#RRGGBB>`, `<red>`, `<bold>`, `<gradient:#FF0000:#FFFF00:#00FF00>текст</gradient>`, `<rainbow>текст</rainbow>`.

## Команды и права

| Команда | Право |
|---------|-------|
| `/totems`, `/totems shop` | `totemsfy.shop` (все) |
| `/totems buy <id> [кол-во]` | `totemsfy.buy` (все) |
| `/totems list`, `/totems balance` | нет |
| `/totems shop <игрок>`, `/totems buy <id> <кол-во> <игрок>` | `totemsfy.admin` (op) |
| `/totems give <игрок> <id или all> [кол-во]` | `totemsfy.admin` |
| `/totems eco <give, take, set, balance> <игрок> [сумма]` | `totemsfy.admin` |
| `/totems pack [install]`, `/totems export <меню>`, `/totems reload` | `totemsfy.admin` |

`totemsfy.use` (все): право на срабатывание тотемов. Алиасы: `/totem`, `/tfy`.

PlaceholderAPI: `%totemsfy_balance%`, `%totemsfy_price_<id>%`, `%totemsfy_name_<id>%`, `%totemsfy_canbuy_<id>%` (yes/no), `%totemsfy_charges_main%`, `%totemsfy_charges_off%`.

## Что проверено

Автотест на живых серверах с ботами (все 26 тотемов, руки, последний заряд, запрет PvP, бездна): Paper 1.16.5, 1.20.4, 1.21.11, 26.4.1 и Folia 1.20.4, 26.3. Магазин: PlayerPoints, Vault, своя экономика, PlaceholderAPI, DeluxeMenus. Шейдеры компилируются и рисуются в OpenGL для всех восьми групп версий.

Не проверено вживую: CMI, ChestCommands, Nexo, Oraxen, ItemsAdder (платные или недоступные для теста) и вид ресурспака в клиенте.

## Сборка

`mvn package`, готовый файл: `target/TotemsFy.jar`. Тексты, `totems.yml`, текстуры и пак генерируются из `tools/totems_data.py` командой `python3 tools/generate.py`.
