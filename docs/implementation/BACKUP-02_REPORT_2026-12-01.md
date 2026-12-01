# BACKUP-02 — регулярное резервное копирование Oracle на Windows-компьютер, 01.12.2026

Пользователь одобрил заново настроить зашифрованный backup production-базы CampusFlow (Oracle VM) на текущий Windows 11 компьютер. Прежняя схема STAB-01/STAB-11 рассчитана на Linux (systemd, локальный Docker).

## Что сделано

- `scripts/oracle-backup/backup.py` сделан кроссплатформенным (Linux-поведение не менялось): блокировка через `msvcrt` вместо `fcntl`, пропуск `fsync` каталога и проверки uid/chmod на Windows, проверка закрытости файлов через ACL (SID Everyone/Users/Authenticated Users недопустимы), настраиваемые `gpg_path`, `ssh_path`, `restore_image`, `NUL` вместо `/dev/null`; исправлен `fsync` шифртекста (на Windows файл открывается `r+b`).
- Новый `WindowsBackend`: dump (`pg_dump` custom через `docker exec`) и tar тома вложений идут по SSH потоком в GnuPG (AES256, ключ из файла), открытые данные на диск компьютера не пишутся. Docker на компьютере нет, поэтому проверка выполняется на VM: одноразовый контейнер `postgres:18.6` (тот же digest, что у production), имя `campusflow-backup-restore-*`, `--network none`, без портов, tmpfs, 2 GiB; расшифрованный на компьютере поток подаётся по SSH в `pg_restore` из stdin; контейнер удаляется в `finally`. Сверяются таблицы и число строк (все таблицы `public`; значение должно совпасть со снятым до или после дампа) и наличие referenced-вложений. Production не останавливался и не менялся.
- Манифест с SHA-256, атомарная публикация набора, хранение 30 последних — прежняя логика.
- `scripts/oracle-backup/windows/`: `install-backup.ps1` (каталоги, ACL через `icacls`, случайный ключ только если его нет, закреплённый host key, `config.json`, регистрация задачи), `run-backup.ps1` (обёртка с журналом), `campusflow-backup-task.xml` (обезличенный экспорт задачи).
- Тесты: `test_backup.py` переведён на кроссплатформенный вид (POSIX-проверки режимов и shell-заглушки пропускаются по платформе), новый `test_windows.py` (16 тестов: сравнение счётчиков, ACL-проверка на реальном файле, команды SSH/GnuPG, логика проверки восстановления на моках, очистка контейнера при ошибках). `python -m unittest test_backup test_windows test_retry_systemd test_integration`: 35 тестов, OK, 9 пропущено (systemd/Docker-зависимые).
- README: раздел «Windows».

## Пути

- Копии: `%USERPROFILE%\.local\share\campusflow-backup\oracle-v1\cfbackup-*`.
- Конфигурация и ключ: `%USERPROFILE%\.config\campusflow-backup\` (`config.json`, `encryption-key`, `known_hosts`, `gnupg\`, `logs\backup.log`); доступ только текущему пользователю (`icacls`, без наследования). Ключ сгенерирован заново (48 случайных байт, base64), не выводился и не в Git. **Его нужно сохранить отдельно.**
- Установленные скрипты: `%USERPROFILE%\.local\lib\campusflow-backup\`.

## Результаты запуска 01.12.2026

- Ручной запуск `backup.py run`: набор `cfbackup-20261201T174947Z-475df3e2`, `database.gpg` 176 096 байт, `attachments.gpg` 10 315 байт (том вложений пуст). Восстановление в изолированном контейнере на VM прошло; число строк совпало с источником (`jhi_user` 2, `cf_invitation` 0, `databasechangelog` 13, `databasechangeloglock` 1, `jhi_authority` 3, `jhi_user_authority` 3, остальные `cf_*` 0; всего 30 таблиц, все совпали), `compared_with_source: true`, referenced_attachments 0.
- Ручная команда `check` на этом наборе: «Restore verified; referenced attachments: 0».
- Запуск через Планировщик (`Start-ScheduledTask`): набор `cfbackup-20261201T175318Z-e4056b81`, exit 0. Первые попытки через задачу вскрыли две ошибки (устаревшая копия `backup.py` в `.local\lib` и падение обёртки на stderr в Windows PowerShell 5.1); обе исправлены.
- На VM после проверок не осталось контейнеров `campusflow-backup-restore-*`.
- Production содержит мало данных (2 пользователя, проектов нет), поэтому положительный случай с реальными вложениями проверен только на unit-тестах.

## Задача Планировщика

Имя «CampusFlow Oracle Backup»; ежедневно 02:30 местного времени; `StartWhenAvailable`; повтор при сбое 3 раза через 10 минут; `RunOnlyIfNetworkAvailable`; запуск на батарее разрешён; один экземпляр; лимит 2 часа; пользователь текущий, `LogonType=Interactive`, `RunLevel=Limited` (без администратора, пароль не хранится). Действие: `powershell.exe -File run-backup.ps1 -Python <python.exe>`.

## Ограничения

- Задача выполняется только когда пользователь вошёл в Windows; при выходе из системы, сне или выключении запуск откладывается до возвращения (пропущенный запуск догоняется).
- Нужны сеть и доступ к VM по SSH; при одновременной потере VM и компьютера копии недоступны, ключ шифрования хранить отдельно.
- Версия `backup.py` в `.local\lib` — копия: после правок в репозитории повторить `install-backup.ps1`.
- Проверка восстановления идёт на самой VM (tmpfs 1 GiB); при росте БД выше этого предела увеличить лимит.
- Повторы по расписанию при входе пользователя могут создать более одного набора в день; хранятся 30 наборов.
- Полная CF-18 по-прежнему зависит от SMTP; данная задача закрывает off-host backup только пока компьютер работает по описанным условиям.
