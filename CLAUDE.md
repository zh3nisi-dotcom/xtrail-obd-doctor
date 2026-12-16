# Правила репозитория · Repository rules

## Документация на трёх языках · Trilingual documentation

Все пояснения для пользователей ведутся на **русском, английском и казахском** языках:

- `README.md` — короткое оглавление с абзацем на каждом языке и ссылками.
- `docs/README.ru.md`, `docs/README.en.md`, `docs/README.kk.md` — полные описания; при изменении функциональности обновлять **все три** одинаково по смыслу.
- `CHANGELOG.md` — каждая новая версия описывается тремя абзацами: **RU**, **EN**, **KK**, новая версия сверху.
- `docs/GLOSSARY.md` — единый словарь терминов RU/EN/KK. Переводить термины **только** по нему; новый термин сначала добавить в глоссарий (статус ⚠️, пока не проверен носителем), затем использовать в текстах. Если термин в глоссарии исправлен — заменить его во всех `docs/README.*.md` и `CHANGELOG.md`.

All user-facing explanations are kept in Russian, English and Kazakh. When behaviour changes, update all three
`docs/README.*.md` files and add a RU/EN/KK entry at the top of `CHANGELOG.md`.
Terminology comes only from `docs/GLOSSARY.md`; add new terms there first.

## Версии · Versions

- Номер версии меняется в `AndroidManifest.xml`, `tools/build.sh` и заголовке `MainActivity.java`.
- APK кладётся в `releases/` с именем `XTrail-OBD-Doctor-vX.Y.Z.apk`.
- Ключ подписи в репозиторий **не** добавлять (`*.keystore` в `.gitignore`).
