import type { CalendarEventType, ConsultationSlotStatus, ConsultationSlotType, Locale } from 'app/shared/api/campusflow';

type Copy = {
  title: string;
  subtitle: string;
  prev: string;
  next: string;
  today: string;
  download: string;
  downloading: string;
  downloadError: string;
  listHeading: string;
  gridLabel: string;
  noEvents: string;
  loadError: string;
  done: string;
  overdue: string;
  eventTypes: Record<CalendarEventType, string>;
  slotTypes: Record<ConsultationSlotType, string>;
  slotStatuses: Record<ConsultationSlotStatus, string>;
  // mentor schedule
  scheduleTitle: string;
  scheduleSubtitle: string;
  createHeading: string;
  fieldType: string;
  fieldStart: string;
  fieldDuration: string;
  fieldLocation: string;
  fieldLocationHint: string;
  fieldRepeat: string;
  fieldRepeatEvery: string;
  minutes: string;
  create: string;
  creating: string;
  created: string;
  slotsHeading: string;
  noSlots: string;
  time: string;
  type: string;
  location: string;
  status: string;
  booking: string;
  actions: string;
  cancelSlot: string;
  cancelReason: string;
  cancelConfirm: string;
  cancelAbort: string;
  cancelledReason: string;
  errOverlap: string;
  errValidation: string;
  errConflict: string;
  errGeneric: string;
  // project panel
  panelTitle: string;
  nextBooking: string;
  noBooking: string;
  openSlots: string;
  noOpenSlots: string;
  noMentor: string;
  book: string;
  bookNote: string;
  bookConfirm: string;
  cancelBooking: string;
  mentor: string;
  note: string;
  errLimit: string;
  errUnavailable: string;
  errStarted: string;
  retry: string;
  loading: string;
};

export const calendarCopy: Record<Locale, Copy> = {
  en: {
    title: 'Calendar',
    subtitle: 'Deadlines of your projects, milestones and tasks, plus booked consultations (Asia/Almaty time).',
    prev: 'Previous month',
    next: 'Next month',
    today: 'Today',
    download: 'Download .ics',
    downloading: 'Preparing…',
    downloadError: 'The calendar file could not be downloaded.',
    listHeading: 'Agenda by day',
    gridLabel: 'Month calendar',
    noEvents: 'No events in this month.',
    loadError: 'The calendar could not be loaded.',
    done: 'done',
    overdue: 'overdue',
    eventTypes: {
      PROJECT_DEADLINE: 'Project deadline',
      MILESTONE_DEADLINE: 'Milestone deadline',
      TASK_DEADLINE: 'Task deadline',
      CONSULTATION: 'Consultation',
      PREDEFENSE: 'Pre-defense',
    },
    slotTypes: { CONSULTATION: 'Consultation', PREDEFENSE: 'Pre-defense' },
    slotStatuses: { OPEN: 'Open', BOOKED: 'Booked', CANCELLED: 'Cancelled' },
    scheduleTitle: 'Consultation schedule',
    scheduleSubtitle: 'Publish consultation and pre-defense slots. Team leaders of your projects can book them.',
    createHeading: 'Add slots',
    fieldType: 'Type',
    fieldStart: 'Start (Almaty time)',
    fieldDuration: 'Duration',
    fieldLocation: 'Room or call link',
    fieldLocationHint: 'Room 214 or https://…',
    fieldRepeat: 'Repeat (number of slots)',
    fieldRepeatEvery: 'Every (days)',
    minutes: 'min',
    create: 'Add',
    creating: 'Adding…',
    created: 'Slots added.',
    slotsHeading: 'Your slots',
    noSlots: 'No slots in the next 90 days.',
    time: 'Time',
    type: 'Type',
    location: 'Location',
    status: 'Status',
    booking: 'Booked by',
    actions: 'Actions',
    cancelSlot: 'Cancel slot',
    cancelReason: 'Reason for cancelling',
    cancelConfirm: 'Confirm cancellation',
    cancelAbort: 'Keep slot',
    cancelledReason: 'Reason',
    errOverlap: 'The slot overlaps another active slot of yours.',
    errValidation: 'Check the fields: the slot must be 10 minutes to 4 hours long and start in the future.',
    errConflict: 'The slot changed. Reload and try again.',
    errGeneric: 'The action failed. Try again.',
    panelTitle: 'Consultations and pre-defense',
    nextBooking: 'Next booking',
    noBooking: 'No upcoming booking.',
    openSlots: 'Open slots of the mentor',
    noOpenSlots: 'The mentor has no open slots yet.',
    noMentor: 'A mentor has not been assigned yet.',
    book: 'Book',
    bookNote: 'Note for the mentor (optional)',
    bookConfirm: 'Confirm booking',
    cancelBooking: 'Cancel booking',
    mentor: 'Mentor',
    note: 'Note',
    errLimit: 'The project already has an upcoming booking of this type.',
    errUnavailable: 'The slot is no longer available.',
    errStarted: 'The slot has already started.',
    retry: 'Try again',
    loading: 'Loading…',
  },
  ru: {
    title: 'Календарь',
    subtitle: 'Дедлайны ваших проектов, этапов и задач, а также записи на консультации (время Asia/Almaty).',
    prev: 'Предыдущий месяц',
    next: 'Следующий месяц',
    today: 'Сегодня',
    download: 'Скачать .ics',
    downloading: 'Подготовка…',
    downloadError: 'Не удалось скачать файл календаря.',
    listHeading: 'Список по дням',
    gridLabel: 'Календарь месяца',
    noEvents: 'В этом месяце событий нет.',
    loadError: 'Не удалось загрузить календарь.',
    done: 'выполнено',
    overdue: 'просрочено',
    eventTypes: {
      PROJECT_DEADLINE: 'Дедлайн проекта',
      MILESTONE_DEADLINE: 'Дедлайн этапа',
      TASK_DEADLINE: 'Дедлайн задачи',
      CONSULTATION: 'Консультация',
      PREDEFENSE: 'Предзащита',
    },
    slotTypes: { CONSULTATION: 'Консультация', PREDEFENSE: 'Предзащита' },
    slotStatuses: { OPEN: 'Свободен', BOOKED: 'Занят', CANCELLED: 'Отменён' },
    scheduleTitle: 'Расписание консультаций',
    scheduleSubtitle: 'Публикуйте слоты консультаций и предзащит. Лидеры команд ваших проектов могут записаться на них.',
    createHeading: 'Добавить слоты',
    fieldType: 'Тип',
    fieldStart: 'Начало (время Алматы)',
    fieldDuration: 'Длительность',
    fieldLocation: 'Аудитория или ссылка на звонок',
    fieldLocationHint: 'Ауд. 214 или https://…',
    fieldRepeat: 'Повторить (число слотов)',
    fieldRepeatEvery: 'Через (дней)',
    minutes: 'мин',
    create: 'Добавить',
    creating: 'Добавление…',
    created: 'Слоты добавлены.',
    slotsHeading: 'Ваши слоты',
    noSlots: 'В ближайшие 90 дней слотов нет.',
    time: 'Время',
    type: 'Тип',
    location: 'Место',
    status: 'Статус',
    booking: 'Запись',
    actions: 'Действия',
    cancelSlot: 'Отменить слот',
    cancelReason: 'Причина отмены',
    cancelConfirm: 'Подтвердить отмену',
    cancelAbort: 'Оставить слот',
    cancelledReason: 'Причина',
    errOverlap: 'Слот пересекается с другим вашим активным слотом.',
    errValidation: 'Проверьте поля: слот должен длиться от 10 минут до 4 часов и начинаться в будущем.',
    errConflict: 'Слот изменился. Обновите страницу и повторите.',
    errGeneric: 'Не удалось выполнить действие. Повторите попытку.',
    panelTitle: 'Консультации и предзащита',
    nextBooking: 'Ближайшая запись',
    noBooking: 'Предстоящих записей нет.',
    openSlots: 'Свободные слоты наставника',
    noOpenSlots: 'У наставника пока нет свободных слотов.',
    noMentor: 'Наставник ещё не назначен.',
    book: 'Записаться',
    bookNote: 'Комментарий наставнику (необязательно)',
    bookConfirm: 'Подтвердить запись',
    cancelBooking: 'Отменить запись',
    mentor: 'Наставник',
    note: 'Комментарий',
    errLimit: 'У проекта уже есть предстоящая запись этого типа.',
    errUnavailable: 'Слот уже недоступен.',
    errStarted: 'Слот уже начался.',
    retry: 'Повторить',
    loading: 'Загрузка…',
  },
  kk: {
    title: 'Күнтізбе',
    subtitle: 'Жобаларыңыздың, кезеңдердің және тапсырмалардың мерзімдері, сондай-ақ кеңеске жазылулар (Asia/Almaty уақыты).',
    prev: 'Алдыңғы ай',
    next: 'Келесі ай',
    today: 'Бүгін',
    download: '.ics жүктеу',
    downloading: 'Дайындалуда…',
    downloadError: 'Күнтізбе файлын жүктеу мүмкін болмады.',
    listHeading: 'Күндер бойынша тізім',
    gridLabel: 'Ай күнтізбесі',
    noEvents: 'Бұл айда оқиғалар жоқ.',
    loadError: 'Күнтізбені жүктеу мүмкін болмады.',
    done: 'орындалды',
    overdue: 'мерзімі өткен',
    eventTypes: {
      PROJECT_DEADLINE: 'Жоба мерзімі',
      MILESTONE_DEADLINE: 'Кезең мерзімі',
      TASK_DEADLINE: 'Тапсырма мерзімі',
      CONSULTATION: 'Кеңес',
      PREDEFENSE: 'Алдын ала қорғау',
    },
    slotTypes: { CONSULTATION: 'Кеңес', PREDEFENSE: 'Алдын ала қорғау' },
    slotStatuses: { OPEN: 'Бос', BOOKED: 'Брондалған', CANCELLED: 'Бас тартылған' },
    scheduleTitle: 'Кеңес кестесі',
    scheduleSubtitle: 'Кеңес және алдын ала қорғау слоттарын жариялаңыз. Жобаларыңыздың команда көшбасшылары жазыла алады.',
    createHeading: 'Слот қосу',
    fieldType: 'Түрі',
    fieldStart: 'Басталуы (Алматы уақыты)',
    fieldDuration: 'Ұзақтығы',
    fieldLocation: 'Аудитория немесе қоңырау сілтемесі',
    fieldLocationHint: '214-аудитория немесе https://…',
    fieldRepeat: 'Қайталау (слот саны)',
    fieldRepeatEvery: 'Әр (күн)',
    minutes: 'мин',
    create: 'Қосу',
    creating: 'Қосылуда…',
    created: 'Слоттар қосылды.',
    slotsHeading: 'Сіздің слоттарыңыз',
    noSlots: 'Алдағы 90 күнде слот жоқ.',
    time: 'Уақыты',
    type: 'Түрі',
    location: 'Орны',
    status: 'Күйі',
    booking: 'Жазылу',
    actions: 'Әрекеттер',
    cancelSlot: 'Слотты болдырмау',
    cancelReason: 'Бас тарту себебі',
    cancelConfirm: 'Бас тартуды растау',
    cancelAbort: 'Слотты қалдыру',
    cancelledReason: 'Себебі',
    errOverlap: 'Слот сіздің басқа белсенді слотыңызбен қиылысады.',
    errValidation: 'Өрістерді тексеріңіз: слот 10 минуттан 4 сағатқа дейін болып, болашақта басталуы тиіс.',
    errConflict: 'Слот өзгерді. Бетті жаңартып, қайталаңыз.',
    errGeneric: 'Әрекет орындалмады. Қайталап көріңіз.',
    panelTitle: 'Кеңестер және алдын ала қорғау',
    nextBooking: 'Жақын жазылу',
    noBooking: 'Алдағы жазылу жоқ.',
    openSlots: 'Жетекшінің бос слоттары',
    noOpenSlots: 'Жетекшіде әзірге бос слот жоқ.',
    noMentor: 'Жетекші әлі тағайындалмаған.',
    book: 'Жазылу',
    bookNote: 'Жетекшіге ескертпе (міндетті емес)',
    bookConfirm: 'Жазылуды растау',
    cancelBooking: 'Жазылудан бас тарту',
    mentor: 'Жетекші',
    note: 'Ескертпе',
    errLimit: 'Жобада осы түрдегі алдағы жазылу бар.',
    errUnavailable: 'Слот енді қолжетімді емес.',
    errStarted: 'Слот басталып кеткен.',
    retry: 'Қайталау',
    loading: 'Жүктелуде…',
  },
};

export const slotErrorMessage = (copy: Copy, code?: string): string => {
  switch (code) {
    case 'slot.overlap':
      return copy.errOverlap;
    case 'request.validation':
    case 'request.invalid':
      return copy.errValidation;
    case 'slot.projectLimit':
      return copy.errLimit;
    case 'slot.unavailable':
      return copy.errUnavailable;
    case 'slot.started':
      return copy.errStarted;
    case 'version.conflict':
    case 'state.conflict':
      return copy.errConflict;
    default:
      return copy.errGeneric;
  }
};
