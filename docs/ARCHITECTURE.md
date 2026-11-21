# Architecture

## 1. Architecture Style

Microservices Architecture.

Each service owns its business logic and data.
Services communicate through APIs or asynchronous messages.

## 2. Initial Services

### Auth Service
- User registration and authentication
- JWT issuance and validation
- User roles and account status

### Job Service
- Job CRUD
- Job categories
- Job search and filtering
- Job status management

## 3. Planned Services

- Company Service
- Application Service
- Notification Service
- Search Service

## 4. Infrastructure

- PostgreSQL
- API Gateway
- Service Discovery
- Redis
- RabbitMQ
- Docker Compose

## 5. Development Strategy

Start with Auth Service and Job Service.
Add infrastructure and other services incrementally.
