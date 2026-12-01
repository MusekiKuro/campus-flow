# Резервные копии Oracle на этом компьютере

Ежедневно в 02:30 Asia/Almaty пользовательский systemd timer запускает копирование PostgreSQL и файлов с Oracle VM по SSH. Если компьютер выключен в заданное время, `Persistent=true` запускает пропущенную задачу после включения пользовательской службы. После каждого запуска пользовательского менеджера предусмотрен дополнительный запуск через пять минут: он сохраняет возможность наверстать предыдущую неудачную попытку даже после выключения компьютера. Если копирование завершилось ошибкой, служба повторяет попытку через пять минут, пока компьютер и пользовательская служба работают; после успеха повторы прекращаются. Запуск при включении может создать дополнительный набор, даже если свежая копия уже существует, поэтому 30 наборов не гарантируют хранение за 30 разных дней.

Для запуска нужны работающий компьютер, сеть, Docker, `ssh`, GnuPG и доступ к VM. Успешный набор публикуется только после проверки расшифровки, восстановления БД во временном изолированном PostgreSQL и наличия файлов, перечисленных в восстановленной БД. Хранятся 30 последних успешных наборов; чужие папки не удаляются. При неудаче прежние наборы сохраняются, ошибка записывается в пользовательский журнал; при каждой неудаче делается попытка показать уведомление рабочего стола. Если графическая сессия ещё не запущена, уведомление может не появиться; последующие неудачи снова вызывают его отправку.

Копии находятся в `~/.local/share/campusflow-backup/oracle-v1/`, а конфигурация, закреплённый SSH host key, SSH-ключ и ключ шифрования — в `~/.config/campusflow-backup/`. Файлы закрыты от других пользователей. **Сохраните копию файла `encryption-key` в другом защищённом месте**: без него расшифровать резервные копии нельзя. Не храните её в Git и не отправляйте в чат. Эта схема защищает от потери VM, но при одновременной потере сервера и компьютера нужна отдельно сохранённая копия данных и ключа.

Каждый набор содержит `database.gpg`, `attachments.gpg` и `manifest.json` с проверочными суммами. Во время копирования открытые dump и tar не записываются на диск: передача защищена SSH, шифрование происходит потоком на компьютере. Снимок БД предшествует архиву вложений; существующий сервер не удаляет подтверждённые blob-файлы физически. Если это поведение изменится, стратегия согласования пары требует пересмотра.

## Проверка состояния

```bash
systemctl --user status campusflow-backup.timer
systemctl --user status campusflow-backup.service
journalctl --user -u campusflow-backup.service -n 30 --no-pager
```

Однократный запуск: `systemctl --user start campusflow-backup.service`. Ручная проверка существующего набора (подставить полный путь к каталогу набора):

```bash
python3 "$HOME/.local/lib/campusflow-backup/backup.py" \
  --config "$HOME/.config/campusflow-backup/config.json" check /полный/путь/cfbackup-...
```

Для изолированных тестов из `scripts/oracle-backup` выполните:

```bash
CAMPUSFLOW_VERIFY_INSTALLED_BACKUP=1 python3 -m unittest -v test_backup test_retry_systemd
```

Тесты используют синтетические копии и временные пользовательские службы systemd, перечитывают конфигурацию менеджера и удаляют созданные ими службы. Реальные копии и сервер они не используют. Уведомление заменяется тестовой службой; интервалы повторов и расписание календаря в некоторых сценариях сокращены. Для тестов systemd нужен доступный пользовательский менеджер; проверка установленной конфигурации включается указанной переменной.

Команда `check` создаёт временный контейнер без сети и базы на tmpfs, затем удаляет только этот контейнер. Для контейнера запрещена подкачка; это проверяется до восстановления. PostgreSQL-образ должен быть доступен локально. Для проверки выделяется до 1 GiB tmpfs; при росте БД выше этого предела потребуется увеличить лимит до надёжного размера. При неудачном запуске не считать старую копию новой; после устранения причины запустить задачу снова.

## Восстановление после потери VM

1. Сохранить комплект из одной папки `cfbackup-*` вместе с отдельно сохранённым `encryption-key`. Проверить комплект командой `check` выше и сохранить последнюю известную рабочую копию нетронутой.
2. Подготовить **новую пустую** PostgreSQL 18 базу и отдельный пустой том файлов, не направлять приложение на них до окончания восстановления. DB-пользователь приложения должен владеть создаваемыми объектами. Не выполнять restore поверх существующей рабочей базы или непустого тома.
3. Расшифровать `database.gpg` через GnuPG в поток `pg_restore --exit-on-error --no-owner --no-acl`, подключённый к пустой базе от имени DB-пользователя приложения. Аналогично расшифровать `attachments.gpg` в поток `tar -xf -` внутри пустого тома. Для удалённой VM передавать потоки через SSH с проверкой host key. Использовать `set -o pipefail`, проверять код завершения каждого потока и не сохранять незашифрованные промежуточные файлы.
4. Сверить восстановленные записи и файлы, права приложения и health; только затем переключать приложение на восстановленную пару. Хранить старый комплект для отката.

Пример потокового восстановления в **уже подготовленную локальную пустую** БД и пустой каталог файлов. Подставьте три значения; для удалённого сервера команды `docker exec` и `tar` нужно выполнить на нём через SSH с закреплённым host key.

```bash
(
  set -euo pipefail
  cf_backup_set="$HOME/.local/share/campusflow-backup/oracle-v1/cfbackup-ЗАМЕНИТЬ"
  cf_restore_container="ИМЯ_НОВОГО_КОНТЕЙНЕРА_POSTGRESQL"
  cf_restore_files="/ПУТЬ/К/НОВОМУ/ПУСТОМУ/КАТАЛОГУ"
  cf_config="$HOME/.config/campusflow-backup"

  test -d "$cf_restore_files"
  test -z "$(find "$cf_restore_files" -mindepth 1 -maxdepth 1 -print -quit)"
  cf_table_count=$(docker exec "$cf_restore_container" sh -ec \
    'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atqc "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname NOT IN (\$\$pg_catalog\$\$,\$\$information_schema\$\$) AND n.nspname NOT LIKE \$\$pg_toast%\$\$ AND c.relkind IN (\$\$r\$\$,\$\$p\$\$,\$\$v\$\$,\$\$m\$\$,\$\$S\$\$)"')
  test "$cf_table_count" = 0
  python3 "$HOME/.local/lib/campusflow-backup/backup.py" --config "$cf_config/config.json" check "$cf_backup_set"

  gpg --homedir "$cf_config/gnupg" --batch --pinentry-mode loopback --passphrase-file "$cf_config/encryption-key" \
    --decrypt "$cf_backup_set/database.gpg" | docker exec -i "$cf_restore_container" sh -ec \
    'exec pg_restore --exit-on-error --no-owner --no-acl -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
  gpg --homedir "$cf_config/gnupg" --batch --pinentry-mode loopback --passphrase-file "$cf_config/encryption-key" \
    --decrypt "$cf_backup_set/attachments.gpg" | tar --no-same-owner --no-same-permissions -xf - -C "$cf_restore_files"
)
```

После извлечения настройте владельца тома для пользователя приложения. Если проверка, восстановление или разархивирование вернули ошибку, не подключайте эту пару к приложению: начните повторно с новых пустых целей.

Установка файлов службы из репозитория на уже настроенном компьютере:

```bash
install -d -m 700 "$HOME/.local/lib/campusflow-backup" "$HOME/.config/systemd/user"
install -m 700 scripts/oracle-backup/backup.py "$HOME/.local/lib/campusflow-backup/backup.py"
install -m 644 scripts/oracle-backup/systemd/campusflow-backup*.service scripts/oracle-backup/systemd/campusflow-backup.timer "$HOME/.config/systemd/user/"
systemctl --user daemon-reload
systemctl --user enable --now campusflow-backup.timer
```

Не запускайте установку без защищённого `config.json` и ключа шифрования; не генерируйте новый ключ поверх старого. Настройка и ключи не входят в Git и Docker-образы.

## Windows (компьютер пользователя, с 01.12.2026, BACKUP-02)

На Windows 11 копирование выполняет тот же `backup.py` (на Windows автоматически выбирается `WindowsBackend`), расписание задаёт Планировщик заданий. Linux/systemd-схема выше не менялась по поведению.

Что делает запуск: `pg_dump` (custom) в контейнере `campusflow-oracle-postgresql-1` и tar тома `campusflow-oracle_attachments` передаются по SSH потоком и сразу шифруются GnuPG (AES256, симметрично, ключ из файла) — открытые данные на диск компьютера не пишутся. Docker на компьютере не нужен: проверка восстановления идёт на VM в одноразовом контейнере `postgres:18.6` (уникальное имя `campusflow-backup-restore-*`, `--network none`, без опубликованных портов, данные на tmpfs, лимит 2 GiB), куда расшифрованный на компьютере поток подаётся через SSH в `pg_restore` из stdin (на диск VM открытый dump не пишется). Затем сравниваются число строк всех таблиц `public` (в т. ч. `jhi_user`, `cf_invitation`, `databasechangelog`, `cf_file_attachment`) с источником, снятым до и после дампа (значение должно совпасть с одним из двух), и проверяется наличие всех referenced-вложений. Контейнер удаляется после проверки; production не останавливается и не меняется. Набор публикуется атомарным переименованием, хранятся 30 последних.

Пути (все в профиле пользователя, доступ только текущему пользователю — `icacls`, без наследования):

| Что | Где |
|---|---|
| Копии | `%USERPROFILE%\.local\share\campusflow-backup\oracle-v1\cfbackup-*` |
| Конфигурация, `encryption-key`, закреплённый `known_hosts`, `gnupg\` | `%USERPROFILE%\.config\campusflow-backup\` |
| Журнал запусков | `%USERPROFILE%\.config\campusflow-backup\logs\backup.log` |
| Установленные скрипты | `%USERPROFILE%\.local\lib\campusflow-backup\` |
| SSH-ключ VM | `%USERPROFILE%\.ssh\oracle.key` (используется существующий) |

**Сохраните копию `encryption-key` в другом защищённом месте** (менеджер паролей, внешний носитель): без него копии не расшифровать. Не храните его в Git, не отправляйте в чат. Установщик никогда не заменяет существующий ключ.

Установка (без прав администратора, из репозитория): `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\oracle-backup\windows\install-backup.ps1`. Скрипт создаёт каталоги и права, ключ (если его нет), закрепляет host key VM из `~/.ssh/known_hosts`, пишет `config.json`, копирует `backup.py` и `run-backup.ps1` и регистрирует задачу **CampusFlow Oracle Backup** (справочный экспорт с обезличенными значениями — `windows/campusflow-backup-task.xml`; живая задача создаётся установщиком). После изменения `backup.py` в репозитории запустите установщик ещё раз: задача использует копию из `.local\lib`.

Задача: ежедневно 02:30 по местному времени; запуск при пропуске (`StartWhenAvailable`); при ошибке 3 повтора с интервалом 10 минут; только при доступной сети; запуск разрешён на батарее; один экземпляр одновременно; лимит выполнения 2 часа; вход `Interactive`, уровень `Limited`. **Ограничения:** задача выполняется только когда пользователь выполнил вход в Windows (пароль не сохраняется, права администратора не нужны); компьютер должен быть включён (сон/выключение откладывают запуск до пробуждения/входа) и иметь сеть и доступ к VM. Дополнительный запуск при входе может создать более одного набора в день.

Проверка и управление:

```powershell
Get-ScheduledTaskInfo -TaskName 'CampusFlow Oracle Backup' | Format-List LastRunTime,LastTaskResult,NextRunTime
Get-Content $env:USERPROFILE\.config\campusflow-backup\logs\backup.log -Tail 20
Start-ScheduledTask -TaskName 'CampusFlow Oracle Backup'      # запуск вручную
Get-ChildItem $env:USERPROFILE\.local\share\campusflow-backup\oracle-v1
# проверка существующего набора (подставьте имя каталога):
python -I $env:USERPROFILE\.local\lib\campusflow-backup\backup.py --config $env:USERPROFILE\.config\campusflow-backup\config.json check $env:USERPROFILE\.local\share\campusflow-backup\oracle-v1\cfbackup-ЗАМЕНИТЬ
```

Восстановление на Windows (в **новую пустую** PostgreSQL 18 на целевом сервере; не поверх рабочей базы): расшифровать `database.gpg` и подать в `pg_restore --exit-on-error --no-owner --no-acl` через SSH, не сохраняя открытый dump. Пример для пустой БД в контейнере `ИМЯ` на VM (Git Bash):

```bash
gpg --homedir ~/.config/campusflow-backup/gnupg --batch --pinentry-mode loopback \
    --passphrase-file ~/.config/campusflow-backup/encryption-key --decrypt "$SET/database.gpg" \
  | ssh oracle "sudo -n docker exec -i ИМЯ pg_restore --exit-on-error --no-owner --no-acl -U \"\$POSTGRES_USER\" -d \"\$POSTGRES_DB\""
# вложения — в пустой том/каталог:
gpg ... --decrypt "$SET/attachments.gpg" | ssh oracle "tar --no-same-owner -xf - -C /ПУТЬ/К/ПУСТОМУ/КАТАЛОГУ"
```

Используйте `gpg.exe` из GnuPG (`C:\Program Files\GnuPG\bin`), а не из Git. Перед переключением приложения сверьте данные и health, как в разделе выше.

Тесты: `python -m unittest test_backup test_windows` из `scripts/oracle-backup` (systemd- и Docker-тесты на Windows пропускаются по платформе).
