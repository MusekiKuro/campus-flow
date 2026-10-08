Ниже готовая документация проекта, которую уже можно использовать как основу для **ТЗ / Project Documentation**.

# Документация проекта CampusFlow

## 1. Название проекта

**CampusFlow — платформа управления университетскими проектами, командами и наставничеством**

## 2. Краткое описание

CampusFlow — веб-платформа для организации и сопровождения студенческих проектов внутри университета.

Система объединяет в одном месте:

- студентов;
- проектные команды;
- наставников;
- проекты;
- задачи;
- этапы выполнения;
- файлы;
- обратную связь;
- оценивание.

Платформа позволяет студентам создавать команды и проекты, распределять задачи, отслеживать прогресс и взаимодействовать с наставниками.

Наставники могут контролировать состояние проектов, оставлять комментарии и оценивать результаты.

Администратор управляет пользователями, проектами, ролями и общей конфигурацией системы.

Проект реализуется как веб-приложение с backend на **Java + Spring Boot**, что соответствует обязательным требованиям итогового проекта курса. Final_Project_Guideline_EN

---

# 3. Проблема

При выполнении университетских проектов информация часто распределена между различными сервисами:

- Telegram;
- WhatsApp;
- Google Drive;
- Google Docs;
- Excel;
- электронной почтой;
- другими системами.

Из-за этого возникают проблемы:

- трудно отслеживать прогресс проекта;
- задачи распределяются неструктурированно;
- преподавателю сложно контролировать несколько команд;
- файлы находятся в разных местах;
- feedback может теряться;
- сложно определить вклад каждого участника;
- нет единой истории работы над проектом.

CampusFlow решает эту проблему созданием единой платформы управления университетскими проектами.

---

# 4. Цель проекта

Разработать веб-платформу, которая позволит студентам, наставникам и администраторам эффективно управлять университетскими проектами на всех этапах их жизненного цикла.

Основные цели:

1. Централизовать информацию о проектах.
2. Организовать работу проектных команд.
3. Обеспечить управление задачами.
4. Позволить наставникам контролировать прогресс.
5. Организовать хранение проектных материалов.
6. Автоматизировать процесс feedback и оценивания.
7. Предоставлять статистику по проектам.

---

# 5. Целевая аудитория

Пользователями системы являются:

### Студенты

Студенты, участвующие в учебных, научных, инновационных и других университетских проектах.

### Наставники

Преподаватели или специалисты, курирующие студенческие проекты.

### Администраторы

Сотрудники университета, отвечающие за управление платформой.

---

# 6. Роли пользователей

В системе предусмотрено три основные роли.

## 6.1 STUDENT

Студент может:

- зарегистрироваться;
- войти в систему;
- редактировать свой профиль;
- создавать проект;
- создавать команду;
- вступать в команду;
- просматривать проекты;
- создавать задачи;
- назначать задачи участникам своей команды;
- изменять статус своих задач;
- оставлять комментарии;
- загружать файлы;
- просматривать feedback наставника;
- отслеживать прогресс проекта.

---

## 6.2 MENTOR

Наставник может:

- авторизоваться;
- просматривать назначенные ему проекты;
- просматривать команды;
- следить за прогрессом;
- просматривать задачи;
- оставлять комментарии;
- оставлять feedback;
- проверять этапы проекта;
- выставлять оценки;
- отмечать проблемные проекты.

---

## 6.3 ADMIN

Администратор может:

- управлять пользователями;
- изменять роли;
- блокировать пользователей;
- удалять пользователей;
- просматривать все проекты;
- назначать наставников;
- управлять категориями проектов;
- управлять проектами;
- просматривать системную статистику.

Таким образом, система превышает минимальное требование методички о наличии минимум двух ролей и role-based authorization. Final_Project_Guideline_EN

---

# 7. Основные сущности системы

## 7.1 User

Информация о пользователе.

Поля:

```text
id
firstName
lastName
email
password
role
createdAt
enabled
```

Role:

```text
STUDENT
MENTOR
ADMIN
```

---

# 7.2 Team

Проектная команда.

Поля:

```text
id
name
description
leaderId
createdAt
```

Команда может содержать несколько студентов.

---

# 7.3 Project

Основная сущность проекта.

Поля:

```text
id
title
description
category
status
teamId
mentorId
startDate
deadline
createdAt
updatedAt
```

Статусы:

```text
DRAFT
SUBMITTED
APPROVED
IN_PROGRESS
REVIEW
COMPLETED
REJECTED
```

---

# 7.4 Task

Задача внутри проекта.

Поля:

```text
id
title
description
projectId
assigneeId
status
priority
deadline
createdAt
updatedAt
```

Статусы:

```text
TODO
IN_PROGRESS
REVIEW
DONE
```

Приоритет:

```text
LOW
MEDIUM
HIGH
CRITICAL
```

---

# 7.5 Comment

Комментарий к задаче или проекту.

Поля:

```text
id
authorId
taskId
text
createdAt
```

---

# 7.6 Milestone

Основной этап проекта.

Например:

```text
Idea Approval
Research
Prototype
Development
Testing
Final Presentation
```

Поля:

```text
id
projectId
title
description
deadline
status
```

Статусы:

```text
NOT_STARTED
IN_PROGRESS
COMPLETED
OVERDUE
```

---

# 7.7 FileAttachment

Файл, прикреплённый к проекту или задаче.

Поля:

```text
id
projectId
uploadedBy
fileName
filePath
fileType
uploadedAt
```

---

# 7.8 Evaluation

Оценка проекта наставником.

Поля:

```text
id
projectId
mentorId
score
feedback
createdAt
```

---

# 8. ER-модель

Основные связи:

```text
User
 │
 ├── member of ───── Team
 │                    │
 │                    │
 │                    ▼
 │                  Project
 │                    │
 │          ┌─────────┼──────────┐
 │          │         │          │
 ▼          ▼         ▼          ▼
Task     Milestone  Comment   FileAttachment
 │
 ▼
User
```

Основные отношения:

```text
User N : M Team

Team 1 : N Project

Project 1 : N Task

Project 1 : N Milestone

Project 1 : N FileAttachment

Project 1 : N Evaluation

User 1 : N Task

User 1 : N Comment

Mentor 1 : N Project
```

Методичка требует минимум три связанные таблицы; в CampusFlow будет значительно более полноценная предметная модель. Final_Project_Guideline_EN

---

# 9. Жизненный цикл проекта

Проект проходит следующие этапы:

```text
DRAFT
  ↓
SUBMITTED
  ↓
APPROVED
  ↓
IN_PROGRESS
  ↓
REVIEW
  ↓
COMPLETED
```

В случае отказа:

```text
SUBMITTED
   ↓
REJECTED
```

### DRAFT

Проект создаётся студентом и пока доступен для редактирования.

### SUBMITTED

Проект отправлен на рассмотрение.

### APPROVED

Проект одобрен.

### IN_PROGRESS

Команда начала работу.

### REVIEW

Работа завершена и отправлена наставнику.

### COMPLETED

Проект успешно завершён.

---

# 10. Управление задачами

Каждый проект содержит задачи.

Пример:

```text
Project: Smart Agriculture Platform

Task 1
Research existing solutions
Status: DONE

Task 2
Database design
Status: DONE

Task 3
Spring Boot API
Status: IN_PROGRESS

Task 4
Frontend
Status: TODO
```

Каждая задача имеет:

- ответственного;
- статус;
- приоритет;
- deadline.

---

# 11. Расчёт прогресса проекта

Прогресс проекта может автоматически рассчитываться на основании завершённых задач.

Формула:

```text
Progress =
Completed Tasks / Total Tasks × 100%
```

Например:

```text
Всего задач: 20
Выполнено: 15

Progress = 75%
```

На интерфейсе:

```text
Project Progress

███████████████░░░░░ 75%
```

---

# 12. Функциональные требования

## Authentication

Система должна позволять:

```text
Register
Login
Logout
JWT Authentication
```

---

## User Management

Администратор должен иметь возможность:

```text
Create User
View User
Update User
Delete User
Change Role
Block User
```

---

## Team Management

```text
Create Team
Update Team
Delete Team
Join Team
Leave Team
Add Member
Remove Member
```

---

## Project Management

```text
Create Project
View Project
Update Project
Delete Project

Submit Project
Approve Project
Reject Project
Assign Mentor
Complete Project
```

---

## Task Management

```text
Create Task
Update Task
Delete Task
Assign User
Change Status
Change Priority
Set Deadline
```

---

# 13. Поиск

Пользователь сможет искать проекты по:

```text
Project name
Description
Student
Team
Mentor
```

---

# 14. Фильтрация

Например:

```text
Status:
IN_PROGRESS

Category:
AI

Mentor:
John Smith
```

Для задач:

```text
Status = TODO
Priority = HIGH
Assignee = User
```

---

# 15. Pagination

API не будет возвращать сразу тысячи объектов.

Например:

```text
GET /api/projects?page=0&size=20
```

---

# 16. Сортировка

Например:

```text
GET /api/projects?sort=createdAt,desc
```

или:

```text
GET /api/tasks?sort=deadline,asc
```

Поиск, filtering, pagination, file upload и notifications подходят под дополнительные возможности, указанные в плане проекта на 11-й неделе. Final_Project_Guideline_EN

---

# 17. Dashboard

## Student Dashboard

Студент видит:

```text
My Projects            3

My Tasks              17

Completed             11

In Progress            4

Overdue                2
```

---

## Mentor Dashboard

Наставник видит:

```text
Assigned Projects      8

Active                  5

Waiting Review          2

Completed               1
```

---

## Admin Dashboard

Администратор:

```text
Users                  480

Students               430

Mentors                 35

Active Projects        124

Completed Projects      89
```

---

# 18. API Architecture

Система использует RESTful API.

Основные endpoint-группы:

```text
/api/auth
/api/users
/api/teams
/api/projects
/api/tasks
/api/milestones
/api/comments
/api/files
/api/evaluations
```

---

# 19. Пример API

## Authentication

```http
POST /api/auth/register
POST /api/auth/login
```

---

## Projects

```http
GET    /api/projects
GET    /api/projects/{id}
POST   /api/projects
PUT    /api/projects/{id}
DELETE /api/projects/{id}
```

---

## Tasks

```http
GET    /api/tasks
GET    /api/tasks/{id}
POST   /api/tasks
PUT    /api/tasks/{id}
DELETE /api/tasks/{id}
```

Дополнительно:

```http
PATCH /api/tasks/{id}/status
PATCH /api/tasks/{id}/assignee
```

---

# 20. Архитектура приложения

Будет использоваться layered architecture.

```text
Frontend
   │
   │ REST API
   ▼
Controller
   │
   ▼
Service
   │
   ▼
Repository
   │
   ▼
PostgreSQL
```

Backend будет разделён на:

```text
controller
service
repository
entity
dto
mapper
security
exception
config
```

Это соответствует критерию архитектуры из методички, где отдельно оценивается разделение Controller / Service / Repository, SOLID и design patterns. Final_Project_Guideline_EN

---

# 21. Backend Technologies

```text
Java 21

Spring Boot

Spring Web

Spring Data JPA

Hibernate

Spring Security

JWT

Bean Validation

PostgreSQL

Maven
```

---

# 22. Frontend

Предлагаемый frontend:

```text
React
TypeScript
Axios
React Router
```

Основные страницы:

```text
Login
Register

Dashboard

Projects
Project Details

Teams

Tasks

Mentor Dashboard

Admin Panel

Profile
```

Хотя frontend согласно методичке является опциональным, наличие полноценного интерфейса позволит лучше продемонстрировать проект. При отсутствии frontend обязательна полная Swagger/OpenAPI-документация. Final_Project_Guideline_EN

---

# 23. Security

Для безопасности используется:

```text
Spring Security
JWT
BCrypt PasswordEncoder
Role Based Access Control
```

Пример:

```text
STUDENT
MENTOR
ADMIN
```

JWT отправляется:

```http
Authorization: Bearer <token>
```

---

# 24. Контроль доступа

Например:

### Student

Может:

```text
GET /projects
POST /projects
POST /tasks
```

Не может:

```text
DELETE /users
CHANGE USER ROLE
ASSIGN MENTOR
```

### Mentor

Может:

```text
VIEW ASSIGNED PROJECTS
ADD FEEDBACK
EVALUATE PROJECT
```

### Admin

Имеет доступ к административным операциям.

---

# 25. Валидация

Используется Bean Validation.

Например:

```java
@NotBlank
@Email
@Size
@NotNull
@Future
```

Проверяться будут:

- email;
- пароль;
- название проекта;
- deadline;
- название задачи;
- оценка;
- обязательные поля.

---

# 26. Обработка ошибок

Будет реализован:

```text
GlobalExceptionHandler
```

Например:

```text
ResourceNotFoundException

AccessDeniedException

ValidationException

UserAlreadyExistsException

InvalidProjectStatusException
```

Ответ API:

```json
{
  "status": 404,
  "message": "Project not found",
  "timestamp": "..."
}
```

Централизованная обработка ошибок прямо требуется методичкой. Final_Project_Guideline_EN

---

# 27. Design Patterns

Методичка требует осмысленное использование минимум двух design patterns. Final_Project_Guideline_EN

В проекте используются:

## Strategy Pattern

Для уведомлений.

```text
NotificationStrategy
        │
 ┌──────┴──────┐
 │             │
 ▼             ▼
Email       InApp
Notification Notification
```

---

## Factory Pattern

```text
NotificationFactory
```

Factory определяет, какой способ уведомления использовать.

Например:

```text
EMAIL
IN_APP
```

---

# 28. Уведомления

Уведомления создаются при событиях:

```text
Mentor assigned
Task assigned
Deadline approaching
Project approved
Project rejected
New feedback
Evaluation received
```

---

# 29. Работа с файлами

Студенты смогут прикреплять:

```text
PDF
DOCX
PPTX
PNG
JPG
ZIP
```

Например:

```text
Final_Report.pdf

Presentation.pptx

Source_Code.zip
```

---

# 30. Тестирование

Используются:

```text
JUnit 5
Mockito
Spring Boot Test
```

Unit tests:

```text
ProjectServiceTest
TaskServiceTest
TeamServiceTest
AuthServiceTest
```

Integration tests:

```text
ProjectControllerIntegrationTest

AuthControllerIntegrationTest
```

Тестирование основной бизнес-логики является отдельным критерием итоговой оценки. Final_Project_Guideline_EN

---

# 31. API Documentation

Для документирования REST API используется:

```text
Swagger
OpenAPI
```

Swagger показывает:

- endpoints;
- request;
- response;
- HTTP status;
- authentication.

---

# 32. Git / GitHub

Исходный код размещается на GitHub.

Коммиты должны отражать реальные этапы разработки:

```text
init Spring Boot project

add PostgreSQL configuration

add User entity

add Team entity

add Project entity

implement project CRUD

implement task CRUD

add JWT authentication

add role authorization

add global exception handler

add project filtering

add project tests
```

Уже к промежуточной защите методичка требует последовательную историю разработки и минимум 15 содержательных коммитов. Final_Project_Guideline_EN

---

# 33. Docker

Планируется использование:

```text
Docker
Docker Compose
```

Контейнеры:

```text
Frontend

Backend

PostgreSQL
```

Запуск:

```bash
docker compose up
```

Docker относится к бонусным возможностям проекта. Final_Project_Guideline_EN

---

# 34. CI/CD

В качестве дополнительной возможности:

```text
GitHub Actions
```

Pipeline:

```text
Push
 ↓
Build
 ↓
Tests
 ↓
Docker build
 ↓
Deploy
```

CI/CD также обозначен в методичке как bonus. Final_Project_Guideline_EN

---

# 35. Deployment

Планируется развернуть приложение в интернете.

Возможная архитектура:

```text
React
  ↓
Web Server
  ↓
Spring Boot API
  ↓
PostgreSQL
```

Для deployment можно использовать:

```text
Render
Railway
VPS
```

---

# 36. Нефункциональные требования

Система должна:

- корректно обрабатывать ошибки;
- защищать приватные endpoint;
- хранить пароли в зашифрованном виде;
- обеспечивать стабильную работу API;
- иметь понятную архитектуру;
- поддерживать масштабирование;
- иметь документацию;
- содержать тесты.

---

# 37. План разработки

Документация проекта хорошо ложится на 15-недельный график из методички. Final_Project_Guideline_EN

### Week 1

Тема и техническое задание.

### Week 2

Архитектура и Use Case.

### Week 3

ER Diagram.

Создание Spring Boot проекта.

Создание GitHub repository.

### Week 4

Entity + Repository.

### Week 5

Service layer.

DTO.

Mapper.

Validation.

### Week 6

REST CRUD API.

### Week 7

Spring Security.

JWT.

Roles.

### Week 8

**MIDTERM**

К этому моменту:

```text
Database ✓

Entities ✓

Repositories ✓

Services ✓

CRUD ✓

JWT ✓

Roles ✓

Git ✓
```

Это соответствует требованиям промежуточной защиты, где основной акцент сделан на работающем backend, БД, CRUD и аутентификации. Final_Project_Guideline_EN

### Week 9

Frontend.

### Week 10

Frontend + Backend integration.

### Week 11

Дополнительный функционал:

```text
Search
Filtering
Pagination
File Upload
Notifications
```

### Week 12

Tests.

### Week 13

Security.

Logging.

Optimization.

### Week 14

Docker.

Deployment.

README.

Swagger.

### Week 15

**FINAL DEFENSE**

---

# 38. Демонстрационный сценарий для защиты

На защите можно показать следующий сценарий.

### Шаг 1

Студент входит:

```text
student@university.kz
```

### Шаг 2

Создаёт команду:

```text
Team: AgroTech
```

### Шаг 3

Создаёт проект:

```text
Smart Agriculture Monitoring System
```

### Шаг 4

ADMIN назначает наставника.

### Шаг 5

Студент создаёт задачи:

```text
Research

Database Design

Backend API

Frontend

Testing
```

### Шаг 6

Назначает задачи участникам.

### Шаг 7

Участник меняет:

```text
TODO
↓
IN_PROGRESS
↓
DONE
```

### Шаг 8

Progress автоматически меняется:

```text
40%
↓
60%
↓
80%
```

### Шаг 9

Наставник оставляет feedback.

### Шаг 10

Студент отправляет проект на REVIEW.

### Шаг 11

Наставник оценивает проект.

### Шаг 12

Проект получает:

```text
COMPLETED
```

Это позволит за несколько минут показать:

- authentication;
- authorization;
- CRUD;
- связи БД;
- business logic;
- frontend;
- REST API;
- роли;
- workflow;
- dashboard.

---

# 39. Ожидаемый результат

В конце разработки должен существовать полностью работающий веб-сервис:

**CampusFlow**

с возможностями:

```text
Authentication
Role Management
Teams
Projects
Tasks
Milestones
Comments
File Upload
Mentor Feedback
Evaluation
Search
Filtering
Pagination
Dashboard
Notifications
Swagger
Tests
Docker
Deployment
```

---

# 40. Технологический стек

Итоговый стек:

```text
BACKEND
Java 21
Spring Boot
Spring Security
Spring Data JPA
Hibernate
JWT
Bean Validation

DATABASE
PostgreSQL

FRONTEND
React
TypeScript
Axios

TESTING
JUnit 5
Mockito

DOCUMENTATION
Swagger / OpenAPI

INFRASTRUCTURE
Docker
Docker Compose
GitHub Actions

VERSION CONTROL
Git
GitHub
```

## Итоговая концепция

**CampusFlow — это централизованная веб-платформа для управления университетскими проектами, которая связывает студентов, команды и наставников и позволяет контролировать весь жизненный цикл проекта — от идеи до итоговой оценки.**

Если реализовать именно этот объём **качественно, а не номинально**, проект практически по пунктам закрывает критерии методички: функциональную полноту, архитектуру, БД/API, тесты, документацию, deployment и демонстрацию на защите. Final_Project_Guideline_EN