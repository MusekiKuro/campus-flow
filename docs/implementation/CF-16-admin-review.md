# CF-16 ADMIN users/categories — независимое scoped review

Дата: 11.10.2026, Asia/Almaty. Reviewer: `/root/cf16_admin_review`, роль reviewer, gpt-6.1-sol/ultra. Рабочая копия: `/home/museki/Документы/CampusFlow`, `campusflow/implementation`.

**Requirements verdict: CHANGES REQUESTED. Quality verdict: CHANGES REQUESTED.** Подтверждены два P1 и три P2. Это замечания, блокирующие приёмку назначенного users/categories delta; полная CF-16 этим review не принимается. Необязательных улучшений в заключении нет.

Проверены фактические 12 файлов из task patch, требования CF-03/CF-16, ADMIN/Category и D6 из DOMAIN_AND_ACCESS/UI_UX_DESIGN, canonical OpenAPI и непосредственно связанные session/draft/request-state paths. HEAD `502847ff…` не использовался как baseline. Исходники, тесты, frozen report, manifests, Git, БД, серверы и общая очередь не изменялись. Единственный записанный файл — это заключение.

## Подтверждённые замечания

### R1 — P1: свежая версия присваивается старому черновику без обнаружения конфликта

**Место:** `src/main/webapp/app/modules/campusflow/admin/users.tsx:203`, вместе с `:123–124` и `:106`; аналогично `admin/categories.tsx:183`, `:109–111`, `:95`.

`fromUser`/`fromCategory` сохраняют `expectedVersion` в черновике. При повторном открытии редактор берёт сохранённые поля, но submit игнорирует версию черновика и отправляет `currentUser?.version ?? target.version` / `currentCategory?.version ?? target.version`. Поэтому поля старой записи сопровождаются новой версией из перечитанного списка. Backend принимает такой PUT, и изменения другого администратора перезаписываются без 409 и сравнения.

**Воспроизведение:** создать edit draft пользователя на v2, отменить редактирование; другой администратор меняет фамилию и получает v3; загрузить страницу и открыть тот же объект. В форме остаётся старая фамилия, но Save отправляет `expectedVersion: 3`. Свежая адресная проверка реального Users наблюдала `draftBaseVersion: 2`, `sentVersion: 3`, `sentLastName: "OldDraft"`, `currentLastName: "Current"`. Categories воспроизводит то же: draft v1 отправлен с v2 и старым `nameEn`.

После настоящего 409 есть второй путь обхода того же требования: Reload записывает latest DTO в `currentUser`, а изменение любого поля делает `writeState='ready'`. Save включается без выбора **Use current values / Keep my edits with current version** и использует latest version. В адресном запуске после latest v3 ушёл PUT с v3 и старой фамилией `Student`, хотя на сервере уже `Current Server Last Name`.

Нужно удерживать версию, на которой основаны поля черновика, и разрешать переход на новую версию только после явного разрешения конфликта. Изменение поля не должно снимать обязательный шаг сравнения.

### R2 — P1: отложенный ответ reconcile для A применяется к уже открытому редактору B

**Место:** `src/main/webapp/app/modules/campusflow/admin/users.tsx:148–160`, `:122–132`, `:446–450`; аналогично `admin/categories.tsx:134–146`, `:109–119`, `:344–346`; общий guard — `admin/admin-state.ts:22–27`.

`session.current()` проверяет account, auth identity и generation списка. Открытие/закрытие редактора и смена target не меняют generation. Поэтому GET A, начатый кнопкой Reload, остаётся «текущим» после открытия B. Его результат попадает в `currentUser/currentCategory` редактора B. **Keep my edits** затем устанавливает target=A, сохраняя поля B, и следующий Save адресует PUT объекту A.

**Воспроизведение:** в одном аккаунте ADMIN открыть A, получить 409, нажать Reload и задержать GET A; открыть B; изменить его email на новый уникальный; завершить GET A отличающимися значениями; нажать Keep my edits и Save. Свежая проверка реального Users зафиксировала PUT `id: 10` с `email: "b-renamed@example.org"`, хотя редактировался B/id11. Для Categories: после трёх новых уникальных имён у B/id6 ушёл PUT A/id5 с `nameEn: "Unique Project Draft"`. Новые уникальные значения исключают защиту от этого случая только за счёт uniqueness constraint. При допустимых остальных полях backend может принять изменение не того объекта.

Успешный PUT/DELETE A после открытия B также вызывает общий `close()` и закрывает новый редактор. Нужен guard конкретного редактора/target и поколения операции, включая close/open и ответы reconcile; account/session guard сам по себе этого не обеспечивает.

### R3 — P2: Cancel → Create снимает запрет повторять неизвестный POST

**Место:** `src/main/webapp/app/modules/campusflow/admin/users.tsx:111–120`, `:134–140`; аналогично `admin/categories.tsx:99–106`, `:121–126`.

После неизвестного POST блокировка хранится только в локальном `unknownCreate`. Cancel и новое открытие сбрасывают флаг, но восстанавливают тот же `new` draft. Повторный Save снова вызывает POST без проверки результата прежнего запроса. Переход со страницы и возврат также теряют этот флаг.

**Воспроизведение:** POST возвращает сетевую ошибку/500; Save отключён; Cancel → Create → Save. Свежий запуск Users: `firstDisabled: true`, `reopenDisabled: false`, `createCalls: 2`. Categories также вызвал create дважды. Никакого GET/reconciliation между этими POST не выполнялось. Если первый запрос успел зафиксироваться, повтор может дать конфликт, а исправление email/имён до повторной отправки может создать вторую запись.

Неопределённый результат должен оставаться связан с account-bound create draft и переживать закрытие/повторное открытие. Возобновление должно требовать проверки актуального результата; просто сбросить локальный флаг недостаточно.

### R4 — P2: пароль включён в общий черновик и остаётся после отмены

**Место:** `src/main/webapp/app/modules/campusflow/admin/users.tsx:109`, `:112`, `:134–141`; после успешного POST — `:194`, `:209`.

`change()` сохраняет весь `UserForm`, включая `password`, в generic `draftState`. Cancel не очищает пароль ни из draft, ни из React state; Create затем восстанавливает секрет. Такой draft также способен пережить истечение сессии через существующий suspend/activate. После успешного POST draft удаляется, но скрытый `form` продолжает содержать пароль, поскольку `close()` не сбрасывает форму.

**Воспроизведение:** ввести пароль в Create user и нажать Cancel. Свежая проверка фактического `draftState.get(7, 'admin-user', 'new')` подтвердила `passwordRetainedInDraft: true` с искусственным sentinel, без вывода самого значения. Пароль отправляется только POST и не логируется новой реализацией, но хранится дольше необходимого, вопреки назначенному требованию.

Нужно исключить пароль из общего account-bound draft и очищать временное password state при завершении/отмене операции, сохраняя необходимые несекретные поля.

### R5 — P2: ошибки 400 у полей игнорируются

**Место:** `src/main/webapp/app/modules/campusflow/admin/users.tsx:212–218`, `:360–381`; аналогично `admin/categories.tsx:192–197`, `:284–302`, `:319–322`.

Canonical Problem и действующий `ApiProblemAdvice.invalidFields` возвращают `fieldErrors`; эти формы их не читают. HTTP400 превращается в общий request state и сообщение **Could not load data. Try again.** без указания ошибочного поля. Input не получает `aria-invalid` и связи с текстом ошибки. Общая Retry в edit запускает GET/reconcile, а не объясняет исправление поля.

**Воспроизведение:** backend отклоняет user PUT с `400 {code:'request.validation', fieldErrors:[{field:'email', code:'Size'}]}` — например, email превышает серверный предел 254, для которого поле UI не имеет `maxLength`. Свежая проверка подтверждает сохранённый ввод, но `ariaInvalid:null`, `ariaDescribedBy:null` и только общий текст ошибки чтения. Одинаковый catch/render path используется для валидации category. Это не выполняет D6 «ошибки связаны с полями» и полноценное локализованное объяснение validation errors.

Нужно отображать локализованные стабильные ошибки для соответствующих полей и связывать их с контролами; сохранение ввода уже работает и должно сохраниться.

## Сопоставление с критериями назначенной части

| Требование                                                    | Вердикт и основание                                                                                                                                                                                                                                                                            |
| ------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Два ADMIN routes, обычным ролям no API call                   | Scoped PASS по фактическому Access wrapper; saved route regression проверяет STUDENT → users без вызова API. Categories использует тот же wrapper. Другие роли/categories отдельно в браузере не запускались.                                                                                  |
| Реальный canonical API, role/enabled server filters и size20  | Scoped PASS по `admin-api.ts` и API fixture; нет локальной массовой загрузки users или выдуманного search parameter.                                                                                                                                                                           |
| CRUD пользователей, роль/enabled/delete; category CRUD/active | Все методы и поля подключены к реальному axios API. Приёмка блокируется R1/R2. Backend ограничения last ADMIN/linked users не обходятся; стабильные коды объясняются.                                                                                                                          |
| Used-category DELETE означает inactive или soft-delete        | Scoped PASS по canonical API, reload реализации и saved component fixture с inactive/version2. Live backend не проверен.                                                                                                                                                                       |
| 400/409/401 сохраняют поля, безопасный account-bound draft    | 400/409 сохранение подтверждено адресно; account/session guards и suspend/activate прочитаны. R1/R2/R4 блокируют безопасность черновиков/ресурса; R5 блокирует ошибки у полей. Реальный 401 с сервером не запускался.                                                                          |
| 409 reload/compare/version и явный выбор                      | FAIL — R1/R2; дополнительные current-value поля не гарантируют сравнение полного snapshot.                                                                                                                                                                                                     |
| Неизвестный POST не успех и не повторяется вслепую            | Первая ошибка не считается успехом; повторная отправка всё же возможна — FAIL R3.                                                                                                                                                                                                              |
| Успех отражает actual entity ID/version                       | POST/PUT возвращают typed DTO, но submit отбрасывает ответ и получает сущности только повторным GET списка. Live proof для созданного ID, версии и записи вне текущих role/page filters отсутствует; это требование не считаю доказанным. R2 отдельно подтверждает неверный target.            |
| Password только POST, без логирования/лишнего хранения        | POST-only и отсутствие нового логирования подтверждены. FAIL по сроку хранения — R4.                                                                                                                                                                                                           |
| kk/ru/en, Swiss, mobile labels, различимые actions            | Все 50 новых ключей одинаковы по набору, старые ключи не изменены. Статически все admin strings локализованы; mobile labels и record-specific edit/delete names присутствуют. Сохранённые PNG согласуются со Swiss. Validation — FAIL R5; полное ручное языковое/keyboard review не выполнено. |

## Проверенные доказательства

В начале review самостоятельно проверены bytes/SHA256: baseline **5/5**, source freeze **12/12**, final source+report **13/13**, drift0. Unified patch восстановлен **в памяти** по пяти baseline copies и семи `/dev/null` additions; результат побайтово совпал со всеми 12 текущими source files. Locale comparison: kk/ru/en добавили по 50 `admin*` keys, ни один прежний key/value не изменён. Routes delta — два импорта, два protected routes; routes.spec delta — один access fixture.

| Артефакт                                     | SHA256 содержимого файла                                           |
| -------------------------------------------- | ------------------------------------------------------------------ |
| `target/cf16-admin/baseline/manifest.json`   | `3b454a5e3eaf0b3605c4dc05ec9c6a1cc49ceaf1523b460e461273504c39717c` |
| `target/cf16-admin/source-freeze-final.json` | `52de911035c5578a837c6514b68f05b1f0be530095377e244d8bc648e9a6a897` |
| `target/cf16-admin/final-manifest.json`      | `c0f48c0d8c587ab521a7b048fd30cada3c6521737bee1bbc0eb64af26d28afc9` |
| `target/cf16-admin/task-source.patch`        | `bb30e9340263a804916215d5660f5fd4d2c0aac3899c3e1b78ecb933a6b1cf2f` |
| `target/cf16-admin/command-ledger.json`      | `be366b0e63e367578f9ad0d88691a914df48f29f5adb193ac00669a57cfdb427` |

Самостоятельно прочитаны точные команды/exits в ledger и сохранённые логи, а не только утверждение автора:

- `full-vitest-final.log`: обычный `vitest run`, 29/29 files, **204/204 tests**, без worker override; ledger exit0. Admin tests — семь component и два API fixtures, route fixture — один новый. Они покрывают первый unknown POST, локализованные имена при update, server filters, DELETE versions, last-ADMIN code и used-category inactive result; R1–R5 не проверяют.
- `typecheck-final.log`, `lint-final-full.log`, `prettier-final.log`: команды совпадают с ledger, успешный вывод/exit0. Эти проверки заново не запускались.
- `build-final.log`: direct Vite production build в собственный outDir, 761 modules, успешное завершение/exit0. Сохранены Sass deprecation warnings. Прежний `npm run build:ui -- --outDir ...` действительно завершился ошибкой entry, это не скрытый PASS.
- RED API/UI — missing modules, RED pagination — отсутствующий метод, RED mobile labels — два падения; сохранённые GREEN логи показывают исправленный исходный scope. Это ограниченное TDD-доказательство, а не покрытие всех сценариев безопасности.
- `browser-qa.mjs`, `browser-qa-final.log`, `browser/results.json`: все API ответы fixture-моки; восемь layout cases при 320/360/768/1440 px, kk/ru/en headings, no overflow/pageErrors, первый unknown user POST блокирует текущую кнопку, Tab попадает на skip link. Самостоятельно просмотрены четыре PNG: users/categories при 320kk и 1440en. Screenshot/editor/full keyboard/400/409/401 coverage не подменяются этой fixture.

**Свежая адресная проверка reviewer:** Node24 через stdin, TypeScript `transpileModule` в памяти, настоящий React + happy-dom + Testing Library. Исполнялись неизменённые `Users`, `Categories`, `useAdminSession`, `draft-state`, `api-client`, `RequestState`; подменены границы API, стабильная session identity и Redux selector, локализованные тексты взяты из текущего en JSON. Новых файлов, suite reports, серверов или браузеров не создавалось. Диагностика проверяет клиентские переходы, не commit настоящей БД. Первоначальный диагностический запуск остановился на ошибочном имени test selector Reload; после замены на действующий locale key оба итоговых запуска exit0.

Итоговые наблюдения, на которых основаны findings:

```json
[
  { "scenario": "password_after_cancel", "passwordRetainedInDraft": true },
  { "scenario": "unknown_user_POST_cancel_reopen", "firstDisabled": true, "reopenDisabled": false, "createCalls": 2 },
  {
    "scenario": "stale_user_draft_rebased_without_comparison",
    "sentVersion": 3,
    "draftBaseVersion": 2,
    "sentLastName": "OldDraft",
    "currentLastName": "Current"
  },
  { "scenario": "user_reconcile_A_applied_after_open_B", "sentId": 10, "sentEmail": "b-renamed@example.org", "expectedEditedId": 11 },
  {
    "scenario": "stale_category_draft_rebased_without_comparison",
    "sentVersion": 2,
    "draftBaseVersion": 1,
    "sentNameEn": "Old Draft",
    "currentNameEn": "Current Math"
  },
  { "scenario": "category_reconcile_A_applied_after_open_B", "sentId": 5, "sentNameEn": "Unique Project Draft", "expectedEditedId": 6 },
  { "scenario": "unknown_category_POST_cancel_reopen", "createCalls": 2 },
  {
    "scenario": "400_field_error",
    "fieldRetained": true,
    "ariaInvalid": null,
    "ariaDescribedBy": null,
    "genericError": "Could not load data. Try again.Try again"
  },
  {
    "scenario": "409_choice_bypassed_by_edit",
    "disabledAfterFieldChange": false,
    "latestVersion": 3,
    "sentVersion": 3,
    "sentLastName": "Student"
  }
]
```

## Границы и следующий шаг координатору

Live users/categories backend UI integration **не выполнена**. Реальные 400/409/401, server normalization/returned ID/version, PostgreSQL constraints и окончательный result после unknown POST этим review не доказаны. Saved fixture и свежая in-memory диагностика не заменяют этот этап. Полные CF-16 mentor/evaluation/projects/teams/admin QA, WCAG assessment, ручное языковое review kk и прежние принятые auth/team implementation review вне поручения.

Передать R1–R5 тому же CF-16 coder; необходимы meaningful regressions stale-draft version, explicit conflict resolution, deferred resource switch, unknown create после cancel/navigation и secret cleanup, а также field-error presentation. Затем review только исправленного delta и проверки конечной frozen версии; после этого — отдельно согласованный live backend этап. Общая TASKS/PROJECT_STATE не менялась.

Конечная повторная сверка после review: source freeze **12/12**, final source+report **13/13**, drift0. Этот результат относится к исходному snapshot до последующих правок coder.

## Воспроизводимый диагностический harness

Ниже оба итоговых diagnostic сценария объединены для повторения из корня проекта. Это фиксация исходной версии, перечисленной в manifest; скрипт читает текущие TSX и не создаёт файлов. JSON выше — наблюдения ранее выполненных двух запусков, а не заявление об отдельном запуске объединённого блока.

```bash
./.tools/node24/bin/node --input-type=module <<'JS'

import fs from 'node:fs';
import { createRequire } from 'node:module';
import ts from 'typescript';
import { Window } from 'happy-dom';
const require=createRequire(import.meta.url); const w=new Window();
for(const name of ['window','document','navigator','HTMLElement','HTMLInputElement','HTMLButtonElement','Node','MutationObserver','getComputedStyle']) Object.defineProperty(globalThis,name,{value:name==='window'?w:name==='getComputedStyle'?w.getComputedStyle.bind(w):w[name],configurable:true});
globalThis.IS_REACT_ACT_ENVIRONMENT=true;
const React=require('react'); const {render,screen,fireEvent,waitFor,cleanup,act}=await import('@testing-library/react');
const root='src/main/webapp/app/modules/campusflow/';
const state={authentication:{account:{id:7}},locale:{currentLocale:'en'}};
const dictionary=JSON.parse(fs.readFileSync('src/main/webapp/i18n/en/campusflow.json','utf8')).campusflow;
const shared={ 'react':React, 'axios':require('axios'), 'app/config/store':{useAppSelector:selector=>selector(state)}, '../shared/locale':{message:(_,key)=>dictionary[key]??key,supportedLocales:['kk','ru','en'],localeNames:{kk:'Қазақша',ru:'Русский',en:'English'}}, 'app/shared/reducers/auth-session':{getAuthSessionIdentity:()=>({epoch:1,token:'fixture'}),isAuthSessionIdentityCurrent:()=>true} };
function load(file){ const module={exports:{}}; const js=ts.transpileModule(fs.readFileSync(root+file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.React,esModuleInterop:true,target:ts.ScriptTarget.ES2022}}).outputText; new Function('require','module','exports',js)(name=>{if(name.endsWith('.scss'))return {};if(name in shared)return shared[name];throw new Error('Unknown import '+name);},module,module.exports);return module.exports; }
const drafts=load('shared/draft-state.ts').draftState; shared['../shared/draft-state']={draftState:drafts}; shared['../shared/api-client']=load('shared/api-client.ts'); shared['../shell/request-state']=load('shell/request-state.tsx'); shared['./admin-state']=load('admin/admin-state.ts');
const baseUser={id:10,firstName:'A',lastName:'Student',email:'a@example.org',role:'STUDENT',preferredLocale:'en',enabled:true,version:2,createdAt:'2026-10-10T00:00:00Z'};
const secondUser={...baseUser,id:11,firstName:'B',email:'b@example.org'};
const baseCategory={id:5,nameKk:'Математика',nameRu:'Математика',nameEn:'Mathematics',descriptionKk:'',descriptionRu:'',descriptionEn:'',active:true,version:1};
const secondCategory={...baseCategory,id:6,nameKk:'Жоба',nameRu:'Проект',nameEn:'Projects'};
const api={}; shared['./admin-api']={adminApi:api}; const Users=load('admin/users.tsx').Users;const Categories=load('admin/categories.tsx').Categories;
const page=items=>({content:items,page:0,size:20,totalElements:items.length,totalPages:1});
const setup=async(component=Users,items=[baseUser])=>{cleanup();drafts.clear();drafts.activate(7);api.users=async()=>page(items);api.categories=async()=>items;render(React.createElement(component));await screen.findByText(component===Users?'a@example.org':items[0].nameEn);};
const click=name=>fireEvent.click(screen.getByRole('button',{name,exact:true})); const change=(name,value)=>fireEvent.change(screen.getByLabelText(name),{target:{value}});
const results=[];function result(value){results.push(value);console.log(JSON.stringify(value));}
await setup();click('Create user');change('First name','Dana');change('Last name','Test');change('Email','dana@example.org');change(/Password/,'sentinel-password');click('Cancel');result({scenario:'password_after_cancel',passwordRetainedInDraft:drafts.get(7,'admin-user','new')?.password==='sentinel-password'});
let creates=0;api.createUser=async()=>{creates++;throw new Error('offline');};click('Create user');click('Save user');await screen.findByText(/result is unknown/i);const firstDisabled=screen.getByRole('button',{name:'Save user'}).disabled;click('Cancel');click('Create user');const reopenDisabled=screen.getByRole('button',{name:'Save user'}).disabled;click('Save user');await waitFor(()=>{if(creates!==2)throw new Error('waiting second create');});result({scenario:'unknown_user_POST_cancel_reopen',firstDisabled,reopenDisabled,createCalls:creates});
await setup(Users,[{...baseUser,version:3,lastName:'Current'}]);drafts.set(7,'admin-user','10',{...baseUser,lastName:'OldDraft',password:'',expectedVersion:2});let update;
api.updateUser=async(id,form)=>{update={id,...form};return {...baseUser,...form,version:4};};click('Edit A Current');click('Save user');await waitFor(()=>{if(!update)throw new Error('waiting PUT');});result({scenario:'stale_user_draft_rebased_without_comparison',sentVersion:update.expectedVersion,draftBaseVersion:2,sentLastName:update.lastName,currentLastName:'Current'});
await setup(Users,[baseUser,secondUser]);api.updateUser=async()=>{throw {isAxiosError:true,response:{status:409,data:{code:'version.conflict'}}};};click('Edit A Student');change('First name','A edited');click('Save user');await screen.findByText(dictionary.conflict);let resolveRead;api.user=()=>new Promise(resolve=>{resolveRead=resolve;});click(dictionary.reload);click('Edit B Student');change('Email','b-renamed@example.org');await act(async()=>{resolveRead({...baseUser,version:3,firstName:'A current'});});await screen.findByText('Current server values');click('Keep my edits with current version');update=undefined;api.updateUser=async(id,form)=>{update={id,...form};return {...baseUser,...form,version:4};};click('Save user');await waitFor(()=>{if(!update)throw new Error('waiting raced PUT');});result({scenario:'user_reconcile_A_applied_after_open_B',sentId:update.id,sentEmail:update.email,expectedEditedId:11});
await setup(Categories,[{...baseCategory,version:2,nameEn:'Current Math'}]);drafts.set(7,'admin-category','5',{...baseCategory,nameEn:'Old Draft',expectedVersion:1});update=undefined;
api.updateCategory=async(id,form)=>{update={id,...form};return {...baseCategory,...form,version:3};};click('Edit Current Math');click('Save category');await waitFor(()=>{if(!update)throw new Error('waiting category PUT');});result({scenario:'stale_category_draft_rebased_without_comparison',sentVersion:update.expectedVersion,draftBaseVersion:1,sentNameEn:update.nameEn,currentNameEn:'Current Math'});
await setup(Categories,[baseCategory,secondCategory]);api.updateCategory=async()=>{throw {isAxiosError:true,response:{status:409,data:{code:'version.conflict'}}};};click('Edit Mathematics');change('Name in English','Edited Math');click('Save category');await screen.findByText(dictionary.conflict);api.category=()=>new Promise(resolve=>{resolveRead=resolve;});click(dictionary.reload);click('Edit Projects');change('Name in Kazakh','Бірегей жаңа жоба');change('Name in Russian','Новый уникальный проект');change('Name in English','Unique Project Draft');await act(async()=>{resolveRead({...baseCategory,version:2,nameEn:'Current Math'});});await screen.findByText('Current server values');click('Keep my edits with current version');update=undefined;api.updateCategory=async(id,form)=>{update={id,...form};return {...baseCategory,...form,version:3};};click('Save category');await waitFor(()=>{if(!update)throw new Error('waiting raced category PUT');});result({scenario:'category_reconcile_A_applied_after_open_B',sentId:update.id,sentNameEn:update.nameEn,expectedEditedId:6});
await setup(Categories,[baseCategory]);creates=0;api.createCategory=async()=>{creates++;throw new Error('offline');};click('Create category');change('Name in Kazakh','Жаңа');change('Name in Russian','Новая');change('Name in English','New');click('Save category');await screen.findByText(/result is unknown/i);click('Cancel');click('Create category');click('Save category');await waitFor(()=>{if(creates!==2)throw new Error('waiting second category POST');});result({scenario:'unknown_category_POST_cancel_reopen',createCalls:creates});
cleanup();

let failure={isAxiosError:true,response:{status:400,data:{code:'request.validation',fieldErrors:[{field:'email',code:'Size'}]}}};
await setup();api.updateUser=async()=>{throw failure;};click('Edit A Student');change('Email','invalid-for-server@example.org');click('Save user');await screen.findByText(dictionary.error);console.log(JSON.stringify({scenario:'400_field_error',fieldRetained:screen.getByLabelText('Email').value==='invalid-for-server@example.org',ariaInvalid:screen.getByLabelText('Email').getAttribute('aria-invalid'),ariaDescribedBy:screen.getByLabelText('Email').getAttribute('aria-describedby'),genericError:screen.getByRole('alert').textContent}));
await setup();api.updateUser=async()=>{throw {isAxiosError:true,response:{status:409,data:{code:'version.conflict'}}};};api.user=async()=>({...baseUser,version:3,lastName:'Current Server Last Name'});click('Edit A Student');change('First name','A draft');click('Save user');await screen.findByText(dictionary.conflict);click(dictionary.reload);await screen.findByText('Current server values');change('First name','A amended');const disabled=screen.getByRole('button',{name:'Save user'}).disabled;let put;api.updateUser=async(id,form)=>{put={id,...form};return {...baseUser,...form,version:4};};click('Save user');await waitFor(()=>{if(!put)throw new Error('waiting PUT');});console.log(JSON.stringify({scenario:'409_choice_bypassed_by_edit',disabledAfterFieldChange:disabled,latestVersion:3,sentVersion:put.expectedVersion,sentLastName:put.lastName}));
cleanup();

JS
```
