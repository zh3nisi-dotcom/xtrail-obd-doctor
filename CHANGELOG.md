# Журнал изменений · Changelog · Өзгерістер журналы

🌐 Каждая версия описана на трёх языках · Each version is described in three languages · Әр нұсқа үш тілде сипатталған

---

## 2.0

**RU** — Новый тёмный интерфейс (вариант A «Тёмная панель»): кольцевой индикатор расхода, плитки поездки, цветной баннер системы охлаждения, нижняя навигация «Запись · Анализ · Блоки», тёмные графики. Приложение на трёх языках — английском (по умолчанию), русском и казахском; язык выбирается в «Настройках». Переведены и все тексты анализа.

**EN** — New dark interface (variant A "Dark panel"): ring gauge for fuel use, trip tiles, colour-coded cooling banner, bottom navigation "Record · Analysis · Modules", dark charts. The app is in three languages — English (default), Russian and Kazakh; choose the language in Settings. All analysis texts are translated as well.

**KK** — Жаңа қараңғы интерфейс (A нұсқасы «Қараңғы панель»): отын шығынының сақиналы индикаторы, сапар плиткалары, салқындату жүйесінің түсті баннері, төменгі навигация «Жазу · Талдау · Блоктар», қараңғы графиктер. Қосымша үш тілде — ағылшын (әдепкі), орыс және қазақ; тіл «Баптауларда» таңдалады. Талдау мәтіндері де аударылды.

## 1.4

**RU** — Отдельный экран «Настройки» (значок ⚙): адаптер ELM327, режим опроса («Расход» — быстрее, только нужные параметры; «Полный» — все ~30), коэффициент калибровки, «не гасить экран», демо-запись, удаление записей, версия и ссылка на GitHub. Главный экран и экран анализа освобождены от этих элементов.

**EN** — A separate "Settings" screen (⚙ icon): ELM327 adapter, polling mode ("Fuel" — faster, only the needed parameters; "Full" — all ~30), correction factor, "keep screen on", demo log, deleting logs, version and GitHub link. These controls were removed from the main and analysis screens.

**KK** — Жеке «Баптаулар» экраны (⚙ белгісі): ELM327 адаптері, сұрау режимі («Шығын» — жылдамырақ, тек қажетті көрсеткіштер; «Толық» — барлық ~30), түзету коэффициенті, «экранды сөндірмеу», демо-жазба, жазбаларды жою, нұсқа және GitHub сілтемесі. Бұл басқару элементтері басты экран мен талдау экранынан алынды.

## 1.3.2

**RU** — Точнее определяется открытие термостата. Плато температуры ниже 80 °C не считается открытием, если позже ОЖ поднялась выше (в том числе на холостом ходу); медленный рост на холостых тоже не считается открытием. Добавлен независимый признак пропускающего термостата: на скорости 70+ км/ч мотор заметно холоднее, чем в городе. Проверено на 7 реальных записях T32 и 6 симуляциях.

**EN** — More accurate detection of thermostat opening. A temperature plateau below 80 °C is no longer taken as an opening if the coolant later rises higher (including at idle); a slow rise at idle is not treated as an opening either. Added an independent sign of a leaking thermostat: at 70+ km/h the engine is clearly cooler than in town. Tested on 7 real T32 logs and 6 simulations.

**KK** — Термостаттың ашылуы дәлірек анықталады. 80 °C-тан төмен температура тұрақталуы, егер кейін СС температурасы одан әрі көтерілсе (соның ішінде бос жүрісте), ашылу деп есептелмейді; бос жүрістегі баяу өсу де ашылу емес. Термостаттың сұйықтықты өткізіп жіберуінің тәуелсіз белгісі қосылды: 70+ км/сағ жылдамдықта қозғалтқыш қаладағыдан айтарлықтай суығырақ. T32-нің 7 нақты жазбасында және 6 симуляцияда тексерілді.

## 1.3.1

**RU** — Приложение переименовано: на телефоне «OBD Doctor», в репозитории X-Trail OBD Doctor. Ставится поверх прежних версий.

**EN** — The app was renamed: "OBD Doctor" on the phone, X-Trail OBD Doctor in the repository. Installs over previous versions.

**KK** — Қосымшаның атауы өзгертілді: телефонда «OBD Doctor», репозиторийде X-Trail OBD Doctor. Бұрынғы нұсқалардың үстінен орнатылады.

## 1.3

**RU** — Исправлены ложные срабатывания в сильный мороз: медленный прогрев больше не считается ранним открытием термостата; лямбда считается по медиане; отсечка топлива при сбросе газа не считается «открытым контуром»; сбойные значения угла опережения (63,5°) и датчиков O2 при отсечке исключены из статистики. Наружная температура оценивается по воздуху на впуске. Живой индикатор охлаждения больше не «мигает».

**EN** — Fixed false alarms in severe frost: slow warm-up is no longer reported as an early thermostat opening; lambda uses the median; deceleration fuel cut-off is not counted as "open loop"; invalid timing readings (63.5°) and O2 values during fuel cut are excluded from the statistics. Outside temperature is estimated from intake air. The live cooling indicator no longer flickers.

**KK** — Қатты аяздағы жалған дабылдар түзетілді: баяу қызу енді термостаттың ерте ашылуы деп есептелмейді; лямбда медиана бойынша есептеледі; газды жібергендегі отынды ажырату «ашық контур» деп саналмайды; тұтандыру бұрышының қате мәндері (63,5°) мен отын ажыратылған кездегі O2 датчиктерінің мәндері статистикадан алынып тасталды. Сыртқы температура кірістегі ауа бойынша бағаланады. Салқындатудың тірі индикаторы енді «жыпылықтамайды».

## 1.2

**RU** — Около 30 параметров OBD-II с опросом по приоритетам; анализ системы охлаждения (малый и большой круг, открытие термостата, перегрев, проверка датчиков температуры); все параметры на экране во время записи; таблица мин/сред/макс и многолинейные графики.

**EN** — About 30 OBD-II parameters with prioritised polling; cooling-system analysis (small and big circuit, thermostat opening, overheating, temperature-sensor plausibility); all parameters shown on screen while recording; min/mean/max table and multi-line charts.

**KK** — Басымдық бойынша сұралатын 30-ға жуық OBD-II көрсеткіші; салқындату жүйесін талдау (кіші және үлкен шеңбер, термостаттың ашылуы, қызып кету, температура датчиктерін тексеру); жазу кезінде барлық көрсеткіштер экранда; мин/орташа/макс кестесі және көп сызықты графиктер.

## 1.1

**RU** — Сканер ошибок всех блоков автомобиля (UDS 0x19 / KWP 0x18 по CAN, только чтение).

**EN** — Fault-code scanner for all vehicle modules (UDS 0x19 / KWP 0x18 over CAN, read-only).

**KK** — Көліктің барлық блоктарының қате кодтарын сканерлеу (CAN арқылы UDS 0x19 / KWP 0x18, тек оқу).

## 1.0

**RU** — Логгер OBD-II через ELM327 и анализ причин повышенного расхода топлива.

**EN** — OBD-II logger via ELM327 and analysis of the causes of high fuel consumption.

**KK** — ELM327 арқылы OBD-II жазғышы және отын шығынының артуы себептерін талдау.
