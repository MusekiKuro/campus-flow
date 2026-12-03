import { expect, type Page, type Route } from '@playwright/test';
import type {
  AccountDTO,
  AdminMentorAnalyticsDTO,
  AdminUserDTO,
  CalendarEventsDTO,
  CategoryDTO,
  ConsultationSlotDTO,
  ConsultationSlotsPageDTO,
  DashboardDTO,
  EvaluationDTO,
  GlobalRole,
  InvitationDTO,
  InvitationIssuedDTO,
  InvitationPreviewDTO,
  Locale,
  MentorAnalyticsOverviewDTO,
  MentorBriefResponseDTO,
  MentorPipelineAnalyticsDTO,
  MentorRubricAnalyticsDTO,
  MilestoneDTO,
  MilestoneTemplateDTO,
  MilestoneTemplatePreviewDTO,
  PageAdminUserDTO,
  PageInvitationDTO,
  PageNotificationDTO,
  PageProjectSummaryDTO,
  PageShowcaseProjectDTO,
  PageTaskDTO,
  PeriodComparisonDTO,
  ProjectConsultationsDTO,
  ProjectContributionsDTO,
  ProjectDefenseSheetDTO,
  ProjectDTO,
  ProjectMemberDTO,
  ProjectSummaryDTO,
  ShowcaseCategoryDTO,
  ShowcaseManagementDTO,
  ShowcaseProjectDTO,
  SubmissionReadinessDTO,
  TaskDTO,
  TeamDTO,
  TeamMemberDTO,
  UserSummaryDTO,
} from '../../../../main/webapp/app/shared/api/campusflow';

export type QaPersona = 'PUBLIC' | 'ADMIN' | 'HEAD' | 'MENTOR' | 'STUDENT_LEADER' | 'STUDENT_MEMBER';

export type MockApiContext = {
  persona: QaPersona;
  downloads: string[];
  unhandledRequests: string[];
  mentorBriefRequests: number;
  headForbiddenHits: string[];
  assertNoUnhandledRequests: () => void;
};

const pad2 = (n: number) => String(n).padStart(2, '0');

const formatAlmatyDate = (offsetDays = 0): string => {
  const now = new Date();
  const target = new Date(now.getTime() + offsetDays * 86_400_000);
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat('en-US', {
      timeZone: 'Asia/Almaty',
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    })
      .formatToParts(target)
      .filter(p => p.type !== 'literal')
      .map(p => [p.type, p.value]),
  );
  return `${parts.year}-${parts.month}-${parts.day}`;
};

const futureAlmatyIso = (offsetDays: number, hourAlmaty = 14): string => {
  const day = formatAlmatyDate(offsetDays);
  const utcHour = (hourAlmaty - 5 + 24) % 24;
  return `${day}T${pad2(utcHour)}:00:00Z`;
};

const USERS: Record<Exclude<QaPersona, 'PUBLIC'>, AccountDTO> = {
  ADMIN: {
    id: 1,
    firstName: 'Алия',
    lastName: 'Нурланова',
    email: 'admin@campusflow.test',
    role: 'ADMIN',
    preferredLocale: 'ru',
    enabled: true,
    version: 1,
  },
  HEAD: {
    id: 2,
    firstName: 'Ерлан',
    lastName: 'Сулейменов',
    email: 'head@campusflow.test',
    role: 'HEAD',
    preferredLocale: 'ru',
    enabled: true,
    version: 1,
  },
  MENTOR: {
    id: 3,
    firstName: 'Дамир',
    lastName: 'Касымов',
    email: 'mentor@campusflow.test',
    role: 'MENTOR',
    preferredLocale: 'ru',
    enabled: true,
    version: 1,
  },
  STUDENT_LEADER: {
    id: 4,
    firstName: 'Айгерим',
    lastName: 'Бекова',
    email: 'leader@campusflow.test',
    role: 'STUDENT',
    preferredLocale: 'ru',
    enabled: true,
    version: 1,
  },
  STUDENT_MEMBER: {
    id: 5,
    firstName: 'Тимур',
    lastName: 'Ахметов',
    email: 'member@campusflow.test',
    role: 'STUDENT',
    preferredLocale: 'ru',
    enabled: true,
    version: 1,
  },
};

const toSummary = (u: AccountDTO): UserSummaryDTO => ({ id: u.id, firstName: u.firstName, lastName: u.lastName });

const CATEGORIES: CategoryDTO[] = [
  {
    id: 1,
    nameKk: 'Жасанды интеллект',
    nameRu: 'Искусственный интеллект',
    nameEn: 'Artificial Intelligence',
    descriptionKk: 'ML және NLP жобалары',
    descriptionRu: 'Проекты ML и NLP',
    descriptionEn: 'ML and NLP projects',
    active: true,
    version: 1,
  },
  {
    id: 2,
    nameKk: 'Веб-платформалар',
    nameRu: 'Веб-платформы',
    nameEn: 'Web Platforms',
    descriptionKk: 'Full-stack жүйелер',
    descriptionRu: 'Full-stack системы',
    descriptionEn: 'Full-stack systems',
    active: true,
    version: 1,
  },
];

const SHOWCASE_CATEGORIES: ShowcaseCategoryDTO[] = CATEGORIES.map(c => ({
  id: c.id,
  nameKk: c.nameKk,
  nameRu: c.nameRu,
  nameEn: c.nameEn,
}));

const SHOWCASE_PROJECTS: ShowcaseProjectDTO[] = [
  {
    projectId: 102,
    title: 'Smart Campus Navigation',
    publicSummary: 'Интерактивная карта кампуса с маршрутизацией аудиторий и поддержкой доступности.',
    category: SHOWCASE_CATEGORIES[1],
    teamName: 'Альфа Кампус',
    members: ['Айгерим Бекова', 'Тимур Ахметов'],
    mentorName: 'Дамир Касымов',
    completedOn: formatAlmatyDate(-12),
    externalDemoUrl: 'https://demo.campusflow.example/smart-nav',
  },
  {
    projectId: 104,
    title: 'Kazakh Speech Summarizer',
    publicSummary: 'Автоматическое конспектирование лекций на казахском и русском языках.',
    category: SHOWCASE_CATEGORIES[0],
    teamName: 'Nomad AI',
    members: ['Диана Серик', 'Нурсултан Омаров'],
    mentorName: 'Дамир Касымов',
    completedOn: formatAlmatyDate(-25),
    externalDemoUrl: 'https://demo.campusflow.example/kaz-speech',
  },
];

const json = (route: Route, body: unknown, status = 200) =>
  route.fulfill({
    status,
    contentType: 'application/json; charset=utf-8',
    body: JSON.stringify(body),
  });

const problem = (route: Route, status: number, code: string) =>
  json(
    route,
    {
      status,
      code,
      parameters: {},
      fieldErrors: [],
      correlationId: 'ui-qa-mock',
    },
    status,
  );

export const installMockApi = async (page: Page, persona: QaPersona, initialLocale: Locale = 'ru'): Promise<MockApiContext> => {
  const currentAccount: AccountDTO | undefined = persona === 'PUBLIC' ? undefined : { ...USERS[persona], preferredLocale: initialLocale };

  const downloads: string[] = [];
  const unhandledRequests: string[] = [];
  const headForbiddenHits: string[] = [];
  let mentorBriefRequests = 0;

  // Stateful data stores per test
  const invitations: InvitationDTO[] = [
    {
      id: 11,
      email: 'new.head@campusflow.test',
      role: 'HEAD',
      preferredLocale: 'ru',
      status: 'PENDING',
      expiresAt: futureAlmatyIso(7, 18),
      createdAt: futureAlmatyIso(-1, 10),
      createdByUserId: 1,
      version: 1,
    },
    {
      id: 12,
      email: 'accepted.student@campusflow.test',
      role: 'STUDENT',
      preferredLocale: 'kk',
      status: 'ACCEPTED',
      expiresAt: futureAlmatyIso(5, 18),
      createdAt: futureAlmatyIso(-3, 9),
      createdByUserId: 1,
      acceptedAt: futureAlmatyIso(-2, 11),
      version: 2,
    },
  ];
  let nextInviteId = 13;

  const adminUsers: AdminUserDTO[] = [
    { ...USERS.ADMIN, createdAt: '2026-09-01T06:00:00Z' },
    { ...USERS.HEAD, createdAt: '2026-09-02T06:00:00Z' },
    { ...USERS.MENTOR, createdAt: '2026-09-03T06:00:00Z' },
    {
      id: 6,
      firstName: 'Сауле',
      lastName: 'Жумабаева',
      email: 'mentor2@campusflow.test',
      role: 'MENTOR',
      preferredLocale: 'kk',
      enabled: true,
      version: 1,
      createdAt: '2026-09-04T06:00:00Z',
    },
    { ...USERS.STUDENT_LEADER, createdAt: '2026-09-05T06:00:00Z' },
    { ...USERS.STUDENT_MEMBER, createdAt: '2026-09-06T06:00:00Z' },
  ];

  const teams: TeamDTO[] = [
    {
      id: 10,
      name: 'Альфа Кампус',
      description: 'Учебная команда разработки сервисов кампуса',
      leaderId: USERS.STUDENT_LEADER.id,
      memberCount: 2,
      version: 1,
      createdAt: '2026-09-10T08:00:00Z',
    },
  ];

  const teamMembers: TeamMemberDTO[] = [
    {
      id: 501,
      teamId: 10,
      user: toSummary(USERS.STUDENT_LEADER),
      role: 'LEADER',
      joinedAt: '2026-09-10T08:00:00Z',
      version: 1,
    },
    {
      id: 502,
      teamId: 10,
      user: toSummary(USERS.STUDENT_MEMBER),
      role: 'MEMBER',
      joinedAt: '2026-09-11T08:00:00Z',
      version: 1,
    },
  ];

  const projectMembers: ProjectMemberDTO[] = [
    { id: 601, projectId: 101, user: toSummary(USERS.STUDENT_LEADER), joinedAt: '2026-09-15T08:00:00Z', version: 1 },
    { id: 602, projectId: 101, user: toSummary(USERS.STUDENT_MEMBER), joinedAt: '2026-09-15T08:05:00Z', version: 1 },
  ];

  const projectsMap: Record<number, ProjectDTO> = {
    101: {
      id: 101,
      teamId: 10,
      categoryId: 1,
      mentorId: USERS.MENTOR.id,
      title: 'Интеллектуальный помощник расписания',
      description: 'Система прогнозирования загрузки аудиторий и составления расписания факультета.',
      status: 'IN_PROGRESS',
      startDate: formatAlmatyDate(-30),
      deadline: formatAlmatyDate(14),
      createdByUserId: USERS.STUDENT_LEADER.id,
      problemFlag: false,
      submissionNumber: 1,
      version: 3,
      createdAt: '2026-10-01T08:00:00Z',
      updatedAt: '2026-11-28T10:00:00Z',
    },
    102: {
      id: 102,
      teamId: 10,
      categoryId: 2,
      mentorId: USERS.MENTOR.id,
      title: 'Smart Campus Navigation',
      description: 'Интерактивная карта кампуса с маршрутизацией аудиторий и поддержкой доступности.',
      status: 'COMPLETED',
      startDate: formatAlmatyDate(-75),
      deadline: formatAlmatyDate(-10),
      createdByUserId: USERS.STUDENT_LEADER.id,
      problemFlag: false,
      submissionNumber: 1,
      lastSubmittedAt: futureAlmatyIso(-15, 16),
      version: 5,
      createdAt: '2026-09-15T08:00:00Z',
      updatedAt: futureAlmatyIso(-12, 14),
    },
    103: {
      id: 103,
      teamId: 10,
      categoryId: 1,
      title: 'Аналитика посещаемости лабораторий',
      description: 'Панель мониторинга загрузки учебных лабораторий в реальном времени.',
      status: 'SUBMITTED',
      startDate: formatAlmatyDate(-5),
      deadline: formatAlmatyDate(40),
      createdByUserId: USERS.STUDENT_LEADER.id,
      problemFlag: false,
      submissionNumber: 1,
      version: 1,
      createdAt: '2026-11-25T08:00:00Z',
      updatedAt: '2026-11-26T08:00:00Z',
    },
  };

  const summariesMap: Record<number, ProjectSummaryDTO> = {
    101: {
      id: 101,
      teamId: 10,
      teamName: 'Альфа Кампус',
      categoryId: 1,
      title: projectsMap[101].title,
      status: 'IN_PROGRESS',
      mentor: toSummary(USERS.MENTOR),
      deadline: projectsMap[101].deadline,
      progressPercent: 65,
      version: 3,
    },
    102: {
      id: 102,
      teamId: 10,
      teamName: 'Альфа Кампус',
      categoryId: 2,
      title: projectsMap[102].title,
      status: 'COMPLETED',
      mentor: toSummary(USERS.MENTOR),
      deadline: projectsMap[102].deadline,
      progressPercent: 100,
      version: 5,
    },
    103: {
      id: 103,
      teamId: 10,
      teamName: 'Альфа Кампус',
      categoryId: 1,
      title: projectsMap[103].title,
      status: 'SUBMITTED',
      deadline: projectsMap[103].deadline,
      progressPercent: 0,
      version: 1,
    },
  };

  const tasks: TaskDTO[] = [
    {
      id: 201,
      projectId: 101,
      title: 'Собрать датасет расписания',
      description: 'Выгрузить расписание за 2 семестра',
      assignee: toSummary(USERS.STUDENT_LEADER),
      status: 'DONE',
      priority: 'HIGH',
      deadline: formatAlmatyDate(-3),
      createdByUserId: USERS.STUDENT_LEADER.id,
      overdue: false,
      version: 2,
      createdAt: '2026-11-01T08:00:00Z',
      updatedAt: '2026-11-18T12:00:00Z',
    },
    {
      id: 202,
      projectId: 101,
      title: 'Реализовать алгоритм расчёта конфликтов',
      description: 'Учитывать вместимость аудиторий',
      assignee: toSummary(USERS.STUDENT_MEMBER),
      status: 'IN_PROGRESS',
      priority: 'CRITICAL',
      deadline: formatAlmatyDate(4),
      createdByUserId: USERS.STUDENT_LEADER.id,
      overdue: false,
      version: 1,
      createdAt: '2026-11-10T08:00:00Z',
      updatedAt: '2026-11-29T09:00:00Z',
    },
  ];

  const milestonesByProject: Record<number, MilestoneDTO[]> = {
    101: [
      {
        id: 301,
        projectId: 101,
        title: 'Спецификация требований',
        description: 'Утверждённое ТЗ и схема данных',
        deadline: formatAlmatyDate(-7),
        status: 'COMPLETED',
        overdue: false,
        completedAt: '2026-11-20T10:00:00Z',
        completedBy: toSummary(USERS.STUDENT_LEADER),
        checkedAt: '2026-11-21T09:00:00Z',
        checkedBy: toSummary(USERS.MENTOR),
        checkRemarks: 'Отличная проработка структуры данных.',
        version: 2,
        createdAt: '2026-10-02T08:00:00Z',
        updatedAt: '2026-11-21T09:00:00Z',
      },
      {
        id: 302,
        projectId: 101,
        title: 'Рабочий прототип алгоритма',
        description: 'Прототип и базовые тесты',
        deadline: formatAlmatyDate(6),
        status: 'IN_PROGRESS',
        overdue: false,
        version: 1,
        createdAt: '2026-10-02T08:00:00Z',
        updatedAt: '2026-11-25T08:00:00Z',
      },
    ],
    102: [
      {
        id: 303,
        projectId: 102,
        title: 'Финальный релиз карты',
        description: 'Публикация интерактивной карты кампуса',
        deadline: formatAlmatyDate(-14),
        status: 'COMPLETED',
        overdue: false,
        completedAt: futureAlmatyIso(-15, 12),
        completedBy: toSummary(USERS.STUDENT_LEADER),
        checkedAt: futureAlmatyIso(-14, 15),
        checkedBy: toSummary(USERS.MENTOR),
        version: 2,
        createdAt: '2026-09-16T08:00:00Z',
        updatedAt: futureAlmatyIso(-14, 15),
      },
    ],
  };
  let nextMilestoneId = 310;

  const templates: MilestoneTemplateDTO[] = [
    {
      id: 701,
      categoryId: 1,
      nameKk: 'AI курс кезеңдері',
      nameRu: 'Базовый трек AI-проекта',
      nameEn: 'Standard AI Course Track',
      descriptionKk: 'Деректер, модель және қорғау',
      descriptionRu: 'Сбор данных, прототип модели и предзащита',
      descriptionEn: 'Dataset, model prototype, and pre-defense',
      active: true,
      items: [
        {
          id: 7011,
          sortOrder: 1,
          titleKk: 'Деректерді дайындау',
          titleRu: 'Подготовка датасета',
          titleEn: 'Dataset preparation',
          relativePercent: 30,
        },
        {
          id: 7012,
          sortOrder: 2,
          titleKk: 'Алдын ала қорғау',
          titleRu: 'Предзащита прототипа',
          titleEn: 'Prototype pre-defense',
          relativePercent: 85,
        },
      ],
      version: 1,
      createdAt: '2026-11-01T08:00:00Z',
      updatedAt: '2026-11-01T08:00:00Z',
    },
  ];
  let nextTemplateId = 702;

  const consultationSlots: ConsultationSlotDTO[] = [
    {
      id: 801,
      mentorId: USERS.MENTOR.id,
      mentorName: 'Дамир Касымов',
      slotType: 'CONSULTATION',
      startsAt: futureAlmatyIso(2, 15),
      endsAt: futureAlmatyIso(2, 16),
      location: 'Каб. 304 / Google Meet',
      status: 'BOOKED',
      projectId: 101,
      projectTitle: projectsMap[101].title,
      teamName: 'Альфа Кампус',
      bookedByName: 'Айгерим Бекова',
      bookingNote: 'Обсудить метрики модели',
      version: 2,
    },
    {
      id: 802,
      mentorId: USERS.MENTOR.id,
      mentorName: 'Дамир Касымов',
      slotType: 'PREDEFENSE',
      startsAt: futureAlmatyIso(5, 11),
      endsAt: futureAlmatyIso(5, 12),
      location: 'Аудитория 210',
      status: 'OPEN',
      version: 1,
    },
  ];
  let nextSlotId = 803;

  let showcase102Management: ShowcaseManagementDTO = {
    projectId: 102,
    projectCompleted: true,
    state: 'RECOMMENDED',
    publicSummary: 'Интерактивная карта кампуса с маршрутизацией аудиторий и поддержкой доступности.',
    externalDemoUrl: 'https://demo.campusflow.example/smart-nav',
    recommendedAt: futureAlmatyIso(-11, 12),
    version: 1,
    canRecommend: false,
    canConsent: persona === 'STUDENT_LEADER',
    canPublish: persona === 'ADMIN',
    canHide: persona === 'ADMIN',
  };

  const evaluation102: EvaluationDTO = {
    id: 901,
    projectId: 102,
    mentor: toSummary(USERS.MENTOR),
    ideaScore: 14,
    implementationScore: 27,
    taskScore: 18,
    technicalScore: 17,
    presentationScore: 13,
    totalScore: 89,
    feedback: 'Сильная инженерная реализация, чистая архитектура и понятная демонстрация на предзащите.',
    createdAt: futureAlmatyIso(-12, 13),
    updatedAt: futureAlmatyIso(-12, 13),
    version: 1,
  };

  const buildComparison = (metrics: PeriodComparisonDTO['metrics']): PeriodComparisonDTO => ({
    previousPeriod: { from: '2026-01-01', to: '2026-06-30' },
    metrics,
  });

  const buildAdminAnalytics = (from?: string, to?: string): AdminMentorAnalyticsDTO => ({
    generatedAt: new Date().toISOString(),
    calibrationMinSample: 3,
    departmentAverageScore: 86.5,
    ...(from && to
      ? {
          period: { from, to },
          comparison: buildComparison([
            { key: 'assignedProjects', current: 9, previous: 7, delta: 2 },
            { key: 'completedProjects', current: 5, previous: 3, delta: 2 },
            { key: 'initialReviewMedianHours', current: 8.5, previous: 12.0, delta: -3.5 },
            { key: 'averageScore', current: 86.5, previous: 82.0, delta: 4.5 },
          ]),
        }
      : {}),
    mentors: [
      {
        userId: USERS.MENTOR.id,
        firstName: USERS.MENTOR.firstName,
        lastName: USERS.MENTOR.lastName,
        assignedCount: 5,
        activeCount: 3,
        pendingReviewCount: 1,
        completedCount: 2,
        overdueCount: 0,
        problemCount: 0,
        initialReview: { sampleCount: 5, medianHours: 6.5, averageHours: 7.2 },
        finalReview: { sampleCount: 3, medianHours: 14.0, averageHours: 15.1 },
        calibration: {
          evaluatedCount: 4,
          sufficientSample: true,
          averageTotalScore: 88.5,
          ideaPercent: 92,
          implementationPercent: 89,
          taskPercent: 88,
          technicalPercent: 86,
          presentationPercent: 87,
        },
      },
      {
        userId: 6,
        firstName: 'Сауле',
        lastName: 'Жумабаева',
        assignedCount: 4,
        activeCount: 2,
        pendingReviewCount: 2,
        completedCount: 3,
        overdueCount: 1,
        problemCount: 1,
        initialReview: { sampleCount: 4, medianHours: 11.0, averageHours: 12.4 },
        finalReview: { sampleCount: 2, medianHours: 19.5, averageHours: 20.0 },
        calibration: {
          evaluatedCount: 2,
          sufficientSample: false,
          averageTotalScore: 84.0,
          ideaPercent: 87,
          implementationPercent: 83,
          taskPercent: 85,
          technicalPercent: 82,
          presentationPercent: 84,
        },
      },
    ],
    categories: [
      {
        categoryId: 1,
        nameKk: CATEGORIES[0].nameKk,
        nameRu: CATEGORIES[0].nameRu,
        nameEn: CATEGORIES[0].nameEn,
        submittedCount: 5,
        inProgressCount: 3,
        completedCount: 2,
      },
      {
        categoryId: 2,
        nameKk: CATEGORIES[1].nameKk,
        nameRu: CATEGORIES[1].nameRu,
        nameEn: CATEGORIES[1].nameEn,
        submittedCount: 4,
        inProgressCount: 2,
        completedCount: 3,
      },
    ],
  });

  const buildMentorOverview = (from?: string, to?: string): MentorAnalyticsOverviewDTO => ({
    totalProjects: 4,
    activeProjects: 2,
    atRiskProjects: 1,
    overdueProjects: 1,
    inactiveTeams: 0,
    reviewBottlenecks: 1,
    problemProjects: 1,
    ...(from && to
      ? {
          period: { from, to },
          comparison: buildComparison([
            { key: 'totalProjects', current: 4, previous: 3, delta: 1 },
            { key: 'atRiskProjects', current: 1, previous: 2, delta: -1 },
            { key: 'overdueProjects', current: 1, previous: 1, delta: 0 },
          ]),
        }
      : {}),
    projects: [
      {
        projectId: 101,
        title: projectsMap[101].title,
        teamId: 10,
        teamName: 'Альфа Кампус',
        status: 'IN_PROGRESS',
        deadline: projectsMap[101].deadline,
        progressPercent: 65,
        lastActivityAt: futureAlmatyIso(-1, 12),
        daysSinceActivity: 1,
        riskReasons: ['DEADLINE_AT_RISK'],
        overdueTaskCount: 1,
        uncheckedMilestoneCount: 1,
        problemFlag: false,
      },
      {
        projectId: 102,
        title: projectsMap[102].title,
        teamId: 10,
        teamName: 'Альфа Кампус',
        status: 'COMPLETED',
        deadline: projectsMap[102].deadline,
        progressPercent: 100,
        lastActivityAt: futureAlmatyIso(-12, 13),
        daysSinceActivity: 12,
        riskReasons: [],
        overdueTaskCount: 0,
        uncheckedMilestoneCount: 0,
        problemFlag: false,
      },
    ],
  });

  const buildMentorVelocity = (from?: string, to?: string): MentorPipelineAnalyticsDTO => ({
    stageFunnel: {
      DRAFT: 0,
      SUBMITTED: 1,
      APPROVED: 1,
      REJECTED: 0,
      IN_PROGRESS: 2,
      REVIEW: 1,
      COMPLETED: 2,
    },
    initialRejectionRate: 0.12,
    reviewReturnRate: 0.18,
    medianReviewWaitHours: 14.2,
    ...(from && to
      ? {
          period: { from, to },
          comparison: buildComparison([
            { key: 'tasksDone', current: 24, previous: 19, delta: 5 },
            { key: 'medianReviewWaitHours', current: 14.2, previous: 18.0, delta: -3.8 },
          ]),
        }
      : {}),
    weeklyVelocity: [
      { weekStart: formatAlmatyDate(-28), tasksCreated: 6, tasksDone: 4, milestonesCompleted: 1 },
      { weekStart: formatAlmatyDate(-21), tasksCreated: 8, tasksDone: 7, milestonesCompleted: 1 },
      { weekStart: formatAlmatyDate(-14), tasksCreated: 5, tasksDone: 6, milestonesCompleted: 2 },
      { weekStart: formatAlmatyDate(-7), tasksCreated: 7, tasksDone: 7, milestonesCompleted: 1 },
    ],
  });

  const buildMentorRubric = (from?: string, to?: string): MentorRubricAnalyticsDTO => ({
    evaluatedCount: 4,
    averageTotalScore: 88.5,
    medianTotalScore: 89.0,
    lowestCriterion: 'TECHNICAL',
    ...(from && to
      ? {
          period: { from, to },
          comparison: buildComparison([
            { key: 'evaluatedCount', current: 4, previous: 3, delta: 1 },
            { key: 'averageTotalScore', current: 88.5, previous: 84.5, delta: 4.0 },
          ]),
        }
      : {}),
    criteria: [
      { criterion: 'IDEA', maxPoints: 15, avgScore: 13.8, avgPercent: 92.0, minScore: 12, maxScore: 15 },
      { criterion: 'IMPLEMENTATION', maxPoints: 30, avgScore: 26.7, avgPercent: 89.0, minScore: 24, maxScore: 29 },
      { criterion: 'TASK', maxPoints: 20, avgScore: 17.6, avgPercent: 88.0, minScore: 16, maxScore: 19 },
      { criterion: 'TECHNICAL', maxPoints: 20, avgScore: 17.2, avgPercent: 86.0, minScore: 15, maxScore: 19 },
      { criterion: 'PRESENTATION', maxPoints: 15, avgScore: 13.2, avgPercent: 88.0, minScore: 12, maxScore: 15 },
    ],
    scoreBuckets: [
      { label: '0-49', minScore: 0, maxScore: 49, count: 0 },
      { label: '50-69', minScore: 50, maxScore: 69, count: 0 },
      { label: '70-84', minScore: 70, maxScore: 84, count: 1 },
      { label: '85-100', minScore: 85, maxScore: 100, count: 3 },
    ],
    categoryBreakdown: [
      {
        categoryId: 1,
        nameKk: CATEGORIES[0].nameKk,
        nameRu: CATEGORIES[0].nameRu,
        nameEn: CATEGORIES[0].nameEn,
        evaluatedCount: 2,
        averageTotalScore: 88.0,
      },
      {
        categoryId: 2,
        nameKk: CATEGORIES[1].nameKk,
        nameRu: CATEGORIES[1].nameRu,
        nameEn: CATEGORIES[1].nameEn,
        evaluatedCount: 2,
        averageTotalScore: 89.0,
      },
    ],
  });

  const buildContributions = (projectId: number): ProjectContributionsDTO => ({
    projectId,
    totalDoneTasks: 6,
    participants: [
      {
        user: toSummary(USERS.STUDENT_LEADER),
        teamRole: 'LEADER',
        activeMember: true,
        todoCount: 0,
        inProgressCount: 1,
        reviewCount: 0,
        doneCount: 4,
        overdueTaskCount: 0,
        returnedFromReviewCount: 0,
        commentCount: 7,
        attachmentCount: 3,
        lastActivityAt: futureAlmatyIso(-1, 14),
        flags: [],
      },
      {
        user: toSummary(USERS.STUDENT_MEMBER),
        teamRole: 'MEMBER',
        activeMember: true,
        todoCount: 1,
        inProgressCount: 1,
        reviewCount: 0,
        doneCount: 2,
        overdueTaskCount: 0,
        returnedFromReviewCount: 1,
        commentCount: 3,
        attachmentCount: 1,
        lastActivityAt: futureAlmatyIso(-2, 11),
        flags: ['WORKLOAD_SKEW'],
      },
    ],
  });

  const buildDefenseSheet = (projectId: number): ProjectDefenseSheetDTO => {
    const project = projectsMap[projectId] ?? projectsMap[102];
    const category = CATEGORIES.find(c => c.id === project.categoryId) ?? CATEGORIES[0];
    return {
      projectId: project.id,
      title: project.title,
      description: project.description,
      status: project.status,
      teamName: 'Альфа Кампус',
      category,
      mentor: toSummary(USERS.MENTOR),
      startDate: project.startDate,
      deadline: project.deadline,
      progressPercent: project.status === 'COMPLETED' ? 100 : 65,
      totalTasks: 6,
      doneTasks: project.status === 'COMPLETED' ? 6 : 4,
      completedAt: project.status === 'COMPLETED' ? futureAlmatyIso(-12, 14) : undefined,
      generatedAt: new Date().toISOString(),
      members: [
        {
          user: toSummary(USERS.STUDENT_LEADER),
          teamRole: 'LEADER',
          joinedAt: '2026-09-10T08:00:00Z',
          doneTaskCount: 4,
          totalTaskCount: 4,
          commentCount: 7,
          attachmentCount: 2,
        },
        {
          user: toSummary(USERS.STUDENT_MEMBER),
          teamRole: 'MEMBER',
          joinedAt: '2026-09-11T08:00:00Z',
          doneTaskCount: 2,
          totalTaskCount: 2,
          commentCount: 3,
          attachmentCount: 1,
        },
      ],
      completedMilestones: (milestonesByProject[project.id] ?? []).filter(m => m.status === 'COMPLETED'),
      attachments: [
        {
          id: 951,
          projectId: project.id,
          fileName: 'architecture-report.pdf',
          mediaType: 'application/pdf',
          sizeBytes: 245_760,
          uploadedBy: toSummary(USERS.STUDENT_LEADER),
          uploadedAt: futureAlmatyIso(-14, 16),
          version: 1,
        },
      ],
      evaluation: project.status === 'COMPLETED' ? evaluation102 : undefined,
    };
  };

  const buildDashboard = (role: GlobalRole): DashboardDTO => {
    if (role === 'HEAD') {
      return {
        role: 'HEAD',
        projectCounts: { DRAFT: 1, SUBMITTED: 2, APPROVED: 2, REJECTED: 0, IN_PROGRESS: 5, REVIEW: 2, COMPLETED: 4 },
        problemCount: 1,
        overdueCount: 1,
      };
    }
    if (role === 'ADMIN') {
      return {
        role: 'ADMIN',
        userCounts: { STUDENT: 24, MENTOR: 6, ADMIN: 2 },
        blockedUserCount: 1,
        projectCounts: { DRAFT: 1, SUBMITTED: 2, APPROVED: 2, REJECTED: 0, IN_PROGRESS: 5, REVIEW: 2, COMPLETED: 4 },
        unassignedSubmissionCount: 1,
      };
    }
    if (role === 'MENTOR') {
      return {
        role: 'MENTOR',
        assignedCount: 4,
        activeCount: 2,
        submittedCount: 1,
        reviewCount: 1,
        completedCount: 2,
        problemCount: 1,
        overdueCount: 1,
      };
    }
    return {
      role: 'STUDENT',
      projectCount: 2,
      myTaskCount: 2,
      dueSoonTasks: [tasks[1]],
      recentFeedback: [],
      leaderReviewCount: persona === 'STUDENT_LEADER' ? 1 : 0,
    };
  };

  // Seed sessionStorage before the app boots so authenticated personas enter directly with their session.
  await page.addInitScript(
    ({ authPersona, locale }) => {
      window.sessionStorage.setItem('locale', JSON.stringify(locale));
      if (authPersona !== 'PUBLIC') {
        window.sessionStorage.setItem('jhi-authenticationToken', JSON.stringify(`ui-qa-token-${authPersona}`));
      } else {
        window.sessionStorage.removeItem('jhi-authenticationToken');
      }
    },
    { authPersona: persona, locale: initialLocale },
  );

  await page.route('**/api/**', async route => {
    const req = route.request();
    const method = req.method().toUpperCase();
    const url = new URL(req.url());
    const pathname = url.pathname;
    const role = currentAccount?.role;

    // Enforce HEAD privacy & read-only guard identically to backend SecurityConfiguration.
    if (role === 'HEAD') {
      const headAllowedWrites =
        (method === 'PUT' && pathname === '/api/account') ||
        (method === 'POST' && (pathname === '/api/auth/logout' || /^\/api\/notifications\/\d+\/read$/.test(pathname)));
      if (method !== 'GET' && !headAllowedWrites) {
        headForbiddenHits.push(`${method} ${pathname}`);
        return problem(route, 403, 'access.denied');
      }
      if (/^\/api\/projects\/\d+\/(comments|feedback|attachments|assistant)/.test(pathname)) {
        headForbiddenHits.push(`${method} ${pathname}`);
        return problem(route, 403, 'access.denied');
      }
    }

    // Public endpoints
    if (method === 'GET' && pathname === '/api/public/showcase/categories') {
      return json(route, SHOWCASE_CATEGORIES);
    }
    if (method === 'GET' && pathname === '/api/public/showcase') {
      const catId = url.searchParams.get('categoryId') ? Number(url.searchParams.get('categoryId')) : undefined;
      const q = (url.searchParams.get('q') ?? '').trim().toLocaleLowerCase();
      const filtered = SHOWCASE_PROJECTS.filter(item => {
        if (catId && item.category.id !== catId) return false;
        if (q && !`${item.title} ${item.publicSummary} ${item.teamName}`.toLocaleLowerCase().includes(q)) return false;
        return true;
      });
      const result: PageShowcaseProjectDTO = {
        content: filtered,
        page: 0,
        size: 12,
        totalElements: filtered.length,
        totalPages: filtered.length > 0 ? 1 : 0,
      };
      return json(route, result);
    }
    const showcaseDetailMatch = /^\/api\/public\/showcase\/(\d+)$/.exec(pathname);
    if (method === 'GET' && showcaseDetailMatch) {
      const found = SHOWCASE_PROJECTS.find(item => item.projectId === Number(showcaseDetailMatch[1]));
      return found ? json(route, found) : problem(route, 404, 'showcase.notFound');
    }
    if (method === 'GET' && pathname === '/api/auth/invitation') {
      const token = req.headers()['x-invitation-token'];
      if (token === 'valid-qa-token') {
        const preview: InvitationPreviewDTO = {
          email: 'invited.head@campusflow.test',
          role: 'HEAD',
          preferredLocale: 'ru',
        };
        return json(route, preview);
      }
      return problem(route, 404, 'invitation.invalid');
    }

    // Authenticated gate
    if (!currentAccount) {
      if (pathname === '/api/account') return problem(route, 401, 'session.invalid');
      unhandledRequests.push(`${method} ${pathname}`);
      return problem(route, 401, 'session.invalid');
    }

    // Account & notifications
    if (method === 'GET' && pathname === '/api/account') {
      return json(route, currentAccount);
    }
    if (method === 'PUT' && pathname === '/api/account') {
      const body = req.postDataJSON() as { firstName: string; lastName: string; email: string; preferredLocale: Locale };
      currentAccount.firstName = body.firstName;
      currentAccount.lastName = body.lastName;
      currentAccount.email = body.email;
      currentAccount.preferredLocale = body.preferredLocale;
      currentAccount.version += 1;
      return json(route, currentAccount);
    }
    if (method === 'POST' && pathname === '/api/auth/logout') {
      return route.fulfill({ status: 204 });
    }
    if (method === 'GET' && pathname === '/api/notifications') {
      const empty: PageNotificationDTO = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };
      return json(route, empty);
    }
    if (method === 'GET' && pathname === '/api/dashboard') {
      return json(route, buildDashboard(currentAccount.role));
    }

    // Categories & teams
    if (method === 'GET' && pathname === '/api/categories') {
      return json(route, CATEGORIES);
    }
    if (method === 'GET' && pathname === '/api/teams') {
      return json(route, currentAccount.role === 'STUDENT' ? teams : []);
    }
    if (method === 'GET' && /^\/api\/teams\/\d+\/members$/.test(pathname)) {
      return json(route, teamMembers);
    }

    // Admin invitations
    if (method === 'GET' && pathname === '/api/admin/invitations') {
      const statusFilter = url.searchParams.get('status');
      const rows = statusFilter ? invitations.filter(item => item.status === statusFilter) : invitations;
      const pageBody: PageInvitationDTO = {
        content: rows,
        page: 0,
        size: 20,
        totalElements: rows.length,
        totalPages: rows.length > 0 ? 1 : 0,
      };
      return json(route, pageBody);
    }
    if (method === 'POST' && pathname === '/api/admin/invitations') {
      const body = req.postDataJSON() as { email: string; role: GlobalRole; preferredLocale: Locale };
      const created: InvitationDTO = {
        id: nextInviteId++,
        email: body.email.toLowerCase(),
        role: body.role,
        preferredLocale: body.preferredLocale,
        status: 'PENDING',
        expiresAt: futureAlmatyIso(7, 18),
        createdAt: new Date().toISOString(),
        createdByUserId: currentAccount.id,
        version: 1,
      };
      invitations.unshift(created);
      const issued: InvitationIssuedDTO = {
        invitation: created,
        inviteUrl: `http://127.0.0.1:4179/register?invite=qa-token-${created.id}`,
        emailSent: false,
      };
      return json(route, issued, 201);
    }

    // Admin users
    if (method === 'GET' && pathname === '/api/admin/users') {
      const roleFilter = url.searchParams.get('role');
      const enabledFilter = url.searchParams.get('enabled');
      const rows = adminUsers.filter(u => {
        if (roleFilter && u.role !== roleFilter) return false;
        if (enabledFilter === 'true' && !u.enabled) return false;
        if (enabledFilter === 'false' && u.enabled) return false;
        return true;
      });
      const result: PageAdminUserDTO = {
        content: rows,
        page: 0,
        size: 20,
        totalElements: rows.length,
        totalPages: rows.length > 0 ? 1 : 0,
      };
      return json(route, result);
    }

    // Admin analytics & exports
    if (method === 'GET' && pathname === '/api/admin/analytics/mentors') {
      return json(route, buildAdminAnalytics(url.searchParams.get('from') ?? undefined, url.searchParams.get('to') ?? undefined));
    }
    if (method === 'GET' && pathname === '/api/admin/analytics/mentors.csv') {
      downloads.push(`${pathname}${url.search}`);
      return route.fulfill({
        status: 200,
        headers: {
          'content-type': 'text/csv; charset=utf-8',
          'content-disposition': 'attachment; filename="department-analytics.csv"',
        },
        body: '\uFEFFMentor;Assigned\r\nДамир Касымов;5\r\n',
      });
    }
    if (method === 'GET' && pathname === '/api/admin/analytics/mentors.pdf') {
      downloads.push(`${pathname}${url.search}`);
      return route.fulfill({
        status: 200,
        headers: {
          'content-type': 'application/pdf',
          'content-disposition': 'attachment; filename="department-analytics.pdf"',
        },
        body: Buffer.from('%PDF-1.4\n%%EOF\n'),
      });
    }
    if (method === 'GET' && pathname === '/api/admin/exports/grades.csv') {
      downloads.push(`${pathname}${url.search}`);
      return route.fulfill({
        status: 200,
        headers: {
          'content-type': 'text/csv; charset=utf-8',
          'content-disposition': 'attachment; filename="admin-grades.csv"',
        },
        body: '\uFEFFProject,Score\r\nSmart Campus Navigation,89\r\n',
      });
    }

    // Milestone templates
    if (method === 'GET' && pathname === '/api/milestone-templates') {
      const catId = url.searchParams.get('categoryId') ? Number(url.searchParams.get('categoryId')) : undefined;
      const filtered = catId ? templates.filter(item => !item.categoryId || item.categoryId === catId) : templates;
      return json(route, filtered);
    }
    if (method === 'POST' && pathname === '/api/milestone-templates') {
      const body = req.postDataJSON() as Omit<MilestoneTemplateDTO, 'id' | 'version' | 'createdAt' | 'updatedAt'>;
      const created: MilestoneTemplateDTO = {
        ...body,
        id: nextTemplateId++,
        items: body.items.map((item, idx) => ({ ...item, id: nextTemplateId * 10 + idx, sortOrder: idx + 1 })),
        version: 1,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
      };
      templates.push(created);
      return json(route, created, 201);
    }
    const tplMatch = /^\/api\/milestone-templates\/(\d+)$/.exec(pathname);
    if (tplMatch && method === 'DELETE') {
      const idx = templates.findIndex(item => item.id === Number(tplMatch[1]));
      if (idx >= 0) templates.splice(idx, 1);
      return route.fulfill({ status: 204 });
    }

    // Mentor analytics & exports
    if (method === 'GET' && pathname === '/api/mentor/analytics/overview') {
      return json(route, buildMentorOverview(url.searchParams.get('from') ?? undefined, url.searchParams.get('to') ?? undefined));
    }
    if (method === 'GET' && pathname === '/api/mentor/analytics/velocity') {
      return json(route, buildMentorVelocity(url.searchParams.get('from') ?? undefined, url.searchParams.get('to') ?? undefined));
    }
    if (method === 'GET' && pathname === '/api/mentor/analytics/evaluations') {
      return json(route, buildMentorRubric(url.searchParams.get('from') ?? undefined, url.searchParams.get('to') ?? undefined));
    }
    if (method === 'GET' && pathname === '/api/mentor/exports/grades.csv') {
      downloads.push(`${pathname}${url.search}`);
      return route.fulfill({
        status: 200,
        headers: {
          'content-type': 'text/csv; charset=utf-8',
          'content-disposition': 'attachment; filename="mentor-grades.csv"',
        },
        body: '\uFEFFProject,Score\r\nSmart Campus Navigation,89\r\n',
      });
    }
    if (method === 'GET' && pathname === '/api/mentor/exports/analytics.csv') {
      downloads.push(`${pathname}${url.search}`);
      return route.fulfill({
        status: 200,
        headers: {
          'content-type': 'text/csv; charset=utf-8',
          'content-disposition': 'attachment; filename="mentor-analytics.csv"',
        },
        body: '\uFEFFMetric;Value\r\nTotal;4\r\n',
      });
    }

    // Calendar & consultation slots
    if (method === 'GET' && pathname === '/api/calendar/events') {
      const from = url.searchParams.get('from') ?? formatAlmatyDate(-15);
      const to = url.searchParams.get('to') ?? formatAlmatyDate(30);
      const body: CalendarEventsDTO = {
        from,
        to,
        events: [
          {
            id: 'project-101',
            type: 'PROJECT_DEADLINE',
            title: projectsMap[101].title,
            date: formatAlmatyDate(2),
            allDay: true,
            projectId: 101,
            projectTitle: projectsMap[101].title,
            status: 'IN_PROGRESS',
            done: false,
            overdue: false,
          },
          {
            id: 'milestone-302',
            type: 'MILESTONE_DEADLINE',
            title: 'Рабочий прототип алгоритма',
            date: formatAlmatyDate(4),
            allDay: true,
            projectId: 101,
            projectTitle: projectsMap[101].title,
            status: 'IN_PROGRESS',
            done: false,
            overdue: false,
          },
          {
            id: 'slot-801',
            type: 'CONSULTATION',
            title: 'Консультация: Альфа Кампус',
            date: formatAlmatyDate(2),
            allDay: false,
            startsAt: consultationSlots[0].startsAt,
            endsAt: consultationSlots[0].endsAt,
            projectId: 101,
            projectTitle: projectsMap[101].title,
            status: 'BOOKED',
            done: false,
            overdue: false,
            location: consultationSlots[0].location,
          },
        ],
      };
      return json(route, body);
    }
    if (method === 'GET' && pathname === '/api/calendar/events.ics') {
      downloads.push(`${pathname}${url.search}`);
      return route.fulfill({
        status: 200,
        headers: {
          'content-type': 'text/calendar; charset=utf-8',
          'content-disposition': 'attachment; filename="campusflow.ics"',
        },
        body: 'BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n',
      });
    }
    if (method === 'GET' && pathname === '/api/consultation-slots') {
      const body: ConsultationSlotsPageDTO = {
        from: url.searchParams.get('from') ?? formatAlmatyDate(0),
        to: url.searchParams.get('to') ?? formatAlmatyDate(90),
        slots: consultationSlots,
      };
      return json(route, body);
    }
    if (method === 'POST' && pathname === '/api/consultation-slots') {
      const body = req.postDataJSON() as {
        slotType: 'CONSULTATION' | 'PREDEFENSE';
        startsAt: string;
        endsAt: string;
        location: string;
      };
      const created: ConsultationSlotDTO = {
        id: nextSlotId++,
        mentorId: USERS.MENTOR.id,
        mentorName: 'Дамир Касымов',
        slotType: body.slotType,
        startsAt: body.startsAt,
        endsAt: body.endsAt,
        location: body.location,
        status: 'OPEN',
        version: 1,
      };
      consultationSlots.push(created);
      return json(route, [created], 201);
    }
    const bookSlotMatch = /^\/api\/consultation-slots\/(\d+)\/actions\/book$/.exec(pathname);
    if (method === 'POST' && bookSlotMatch) {
      const slot = consultationSlots.find(s => s.id === Number(bookSlotMatch[1]));
      if (!slot) return problem(route, 404, 'slot.notFound');
      const body = req.postDataJSON() as { projectId: number; note?: string };
      slot.status = 'BOOKED';
      slot.projectId = body.projectId;
      slot.projectTitle = projectsMap[body.projectId]?.title;
      slot.teamName = 'Альфа Кампус';
      slot.bookedByName = `${currentAccount.firstName} ${currentAccount.lastName}`;
      slot.bookingNote = body.note;
      slot.version += 1;
      return json(route, slot);
    }

    // Projects & workspace endpoints
    if (method === 'GET' && pathname === '/api/projects') {
      const mentorAssigned = url.searchParams.get('mentorAssigned');
      const status = url.searchParams.get('status');
      const allSummaries = Object.values(summariesMap).filter(item => {
        if (mentorAssigned === 'false' && item.mentor) return false;
        if (mentorAssigned === 'true' && !item.mentor) return false;
        if (status && item.status !== status) return false;
        return true;
      });
      const result: PageProjectSummaryDTO = {
        content: allSummaries,
        page: 0,
        size: 20,
        totalElements: allSummaries.length,
        totalPages: allSummaries.length > 0 ? 1 : 0,
      };
      return json(route, result);
    }
    const projectDetailMatch = /^\/api\/projects\/(\d+)$/.exec(pathname);
    if (method === 'GET' && projectDetailMatch) {
      const found = projectsMap[Number(projectDetailMatch[1])];
      return found ? json(route, found) : problem(route, 404, 'project.notFound');
    }
    const projectSummaryMatch = /^\/api\/projects\/(\d+)\/summary$/.exec(pathname);
    if (method === 'GET' && projectSummaryMatch) {
      const found = summariesMap[Number(projectSummaryMatch[1])];
      return found ? json(route, found) : problem(route, 404, 'project.notFound');
    }
    const projectMembersMatch = /^\/api\/projects\/(\d+)\/members$/.exec(pathname);
    if (method === 'GET' && projectMembersMatch) {
      const pid = Number(projectMembersMatch[1]);
      return json(
        route,
        projectMembers.map(m => ({ ...m, projectId: pid })),
      );
    }
    const readinessMatch = /^\/api\/projects\/(\d+)\/readiness$/.exec(pathname);
    if (method === 'GET' && readinessMatch) {
      const readiness: SubmissionReadinessDTO = {
        taskCount: 2,
        allTasksDone: false,
        allMilestonesCompleted: false,
      };
      return json(route, readiness);
    }
    const contributionsMatch = /^\/api\/projects\/(\d+)\/analytics\/contributions$/.exec(pathname);
    if (method === 'GET' && contributionsMatch) {
      if (persona === 'STUDENT_MEMBER') return problem(route, 403, 'access.denied');
      return json(route, buildContributions(Number(contributionsMatch[1])));
    }
    const defenseSheetMatch = /^\/api\/projects\/(\d+)\/defense-sheet$/.exec(pathname);
    if (method === 'GET' && defenseSheetMatch) {
      return json(route, buildDefenseSheet(Number(defenseSheetMatch[1])));
    }
    const evaluationMatch = /^\/api\/projects\/(\d+)\/evaluation$/.exec(pathname);
    if (method === 'GET' && evaluationMatch) {
      const pid = Number(evaluationMatch[1]);
      return pid === 102 ? json(route, evaluation102) : problem(route, 404, 'evaluation.notFound');
    }
    const projectConsultationsMatch = /^\/api\/projects\/(\d+)\/consultation-slots$/.exec(pathname);
    if (method === 'GET' && projectConsultationsMatch) {
      const pid = Number(projectConsultationsMatch[1]);
      const body: ProjectConsultationsDTO = {
        canBook: persona === 'STUDENT_LEADER' && pid === 101,
        mentorId: USERS.MENTOR.id,
        slots: consultationSlots,
      };
      return json(route, body);
    }

    // Showcase management inside completed project overview
    const showcaseMgmtMatch = /^\/api\/projects\/(\d+)\/showcase$/.exec(pathname);
    if (method === 'GET' && showcaseMgmtMatch) {
      const pid = Number(showcaseMgmtMatch[1]);
      if (pid === 102 && persona !== 'STUDENT_MEMBER' && persona !== 'HEAD') {
        return json(route, showcase102Management);
      }
      return problem(route, 404, 'showcase.notFound');
    }
    const showcaseConsentMatch = /^\/api\/projects\/(\d+)\/showcase\/consent$/.exec(pathname);
    if (method === 'POST' && showcaseConsentMatch) {
      const body = req.postDataJSON() as { publicSummary: string; externalDemoUrl?: string };
      showcase102Management = {
        ...showcase102Management,
        publicSummary: body.publicSummary,
        externalDemoUrl: body.externalDemoUrl,
        leaderConsentedAt: new Date().toISOString(),
        version: (showcase102Management.version ?? 1) + 1,
        canConsent: false,
      };
      return json(route, showcase102Management);
    }

    // Assistant status & mentor AI brief
    const assistantStatusMatch = /^\/api\/projects\/(\d+)\/assistant\/status$/.exec(pathname);
    if (method === 'GET' && assistantStatusMatch) {
      return json(route, { enabled: true, provider: 'openrouter', model: 'openrouter/free' });
    }
    const mentorBriefMatch = /^\/api\/projects\/(\d+)\/assistant\/mentor-brief$/.exec(pathname);
    if (method === 'POST' && mentorBriefMatch) {
      mentorBriefRequests += 1;
      const pid = Number(mentorBriefMatch[1]);
      const brief: MentorBriefResponseDTO = {
        summary: 'Команда уверенно закрыла спецификацию требований; прототип алгоритма расписания выполнен на 65%.',
        risksAndReturns: 'Одна задача возвращалась с проверки; приближается дедлайн этапа прототипа.',
        teamBalance: 'P1 закрыл 4 задачи, P2 закрыл 2 задачи (индикатор перекоса нагрузки).',
        suggestedQuestions: [
          {
            question: 'Какие краевые случаи учтены в алгоритме разрешения конфликтов аудиторий?',
            sources: [
              { id: 'task:202', type: 'TASK', title: 'Реализовать алгоритм расчёта конфликтов', url: `/projects/${pid}/tasks?task=202` },
            ],
          },
          {
            question: 'Готов ли тестовый набор данных для проверки этапа прототипа?',
            sources: [
              {
                id: 'milestone:302',
                type: 'MILESTONE',
                title: 'Рабочий прототип алгоритма',
                url: `/projects/${pid}/milestones?milestoneId=302`,
              },
            ],
          },
          {
            question: 'Как перераспределите задачи на последнюю неделю перед сдачей?',
            sources: [
              { id: `project:${pid}`, type: 'PROJECT', title: projectsMap[pid]?.title ?? 'Проект', url: `/projects/${pid}/overview` },
            ],
          },
        ],
        contextLimited: false,
        asOf: new Date().toISOString(),
        provider: 'openrouter',
        model: 'openrouter/free',
      };
      return json(route, brief);
    }

    // Tasks & milestones & template preview/apply
    if (method === 'GET' && pathname === '/api/tasks') {
      const pid = Number(url.searchParams.get('projectId') || '101');
      const status = url.searchParams.get('status');
      const filtered = tasks.filter(item => item.projectId === pid && (!status || item.status === status));
      const result: PageTaskDTO = {
        content: filtered,
        page: 0,
        size: 20,
        totalElements: filtered.length,
        totalPages: filtered.length > 0 ? 1 : 0,
      };
      return json(route, result);
    }
    if (method === 'GET' && pathname === '/api/my-tasks') {
      const status = url.searchParams.get('status');
      const deadlineTo = url.searchParams.get('deadlineTo');
      const filtered = tasks.filter(item => {
        if (status && item.status !== status) return false;
        if (deadlineTo && item.deadline > deadlineTo) return false;
        return true;
      });
      const result: PageTaskDTO = {
        content: filtered,
        page: 0,
        size: 20,
        totalElements: filtered.length,
        totalPages: filtered.length > 0 ? 1 : 0,
      };
      return json(route, result);
    }
    if (method === 'GET' && pathname === '/api/milestones') {
      const pid = Number(url.searchParams.get('projectId') || '101');
      return json(route, milestonesByProject[pid] ?? []);
    }
    const tplPreviewMatch = /^\/api\/projects\/(\d+)\/milestones\/template-preview$/.exec(pathname);
    if (method === 'GET' && tplPreviewMatch) {
      const pid = Number(tplPreviewMatch[1]);
      const templateId = Number(url.searchParams.get('templateId') || '701');
      const locale = (url.searchParams.get('locale') as Locale) || 'ru';
      const tpl = templates.find(item => item.id === templateId) ?? templates[0];
      const preview: MilestoneTemplatePreviewDTO = {
        templateId: tpl.id,
        locale,
        today: formatAlmatyDate(0),
        projectDeadline: projectsMap[pid]?.deadline ?? formatAlmatyDate(14),
        items: tpl.items.map(item => ({
          sortOrder: item.sortOrder,
          title: locale === 'kk' ? item.titleKk : locale === 'en' ? item.titleEn : item.titleRu,
          description: locale === 'kk' ? item.titleKk : locale === 'en' ? item.titleEn : item.titleRu,
          relativePercent: item.relativePercent,
          deadline: formatAlmatyDate(Math.max(1, Math.round((14 * item.relativePercent) / 100))),
        })),
      };
      return json(route, preview);
    }
    const tplApplyMatch = /^\/api\/projects\/(\d+)\/milestones\/apply-template$/.exec(pathname);
    if (method === 'POST' && tplApplyMatch) {
      const pid = Number(tplApplyMatch[1]);
      const body = req.postDataJSON() as { templateId: number; locale: Locale };
      const tpl = templates.find(item => item.id === body.templateId) ?? templates[0];
      const created: MilestoneDTO[] = tpl.items.map(item => ({
        id: nextMilestoneId++,
        projectId: pid,
        title: body.locale === 'kk' ? item.titleKk : body.locale === 'en' ? item.titleEn : item.titleRu,
        description: body.locale === 'kk' ? item.titleKk : body.locale === 'en' ? item.titleEn : item.titleRu,
        deadline: formatAlmatyDate(Math.max(1, Math.round((14 * item.relativePercent) / 100))),
        status: 'NOT_STARTED',
        overdue: false,
        version: 1,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
      }));
      milestonesByProject[pid] = [...(milestonesByProject[pid] ?? []), ...created];
      return json(route, created, 201);
    }

    unhandledRequests.push(`${method} ${pathname}${url.search}`);
    return problem(route, 500, 'mock.unhandled');
  });

  return {
    persona,
    downloads,
    unhandledRequests,
    get mentorBriefRequests() {
      return mentorBriefRequests;
    },
    headForbiddenHits,
    assertNoUnhandledRequests() {
      expect(unhandledRequests, `Unhandled API calls: ${unhandledRequests.join(', ')}`).toEqual([]);
      expect(headForbiddenHits, `Unexpected HEAD forbidden calls: ${headForbiddenHits.join(', ')}`).toEqual([]);
    },
  };
};
