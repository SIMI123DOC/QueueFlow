# QueueFlow – Intelligent Customer Support Request Routing System

## 1. Project Overview

QueueFlow is a Java-based customer support request routing system designed to manage customer queries and assign them to suitable support agents based on their skills, availability, and request priority.

The system helps improve customer service efficiency by automating request assignment, monitoring waiting times, handling SLA violations, and generating queue analytics.

## 2. Key Features

- **Agent Management:** Register agents, assign skills, update availability, and pause agents.
- **Skill-Based Routing:** Automatically routes customer requests to agents with matching skills.
- **Priority-Based Handling:** Supports High, Medium, and Low priority requests.
- **Multiple Request Channels:** Supports Call, Chat, and Email request types in the database model.
- **SLA Monitoring:** Monitors requests against a default 30-second SLA target and escalates delayed requests.
- **Queue Analytics:** Calculates queue depth, agent availability, SLA breaches, and average waiting time.
- **Custom Exceptions:** Handles missing agents and unavailable agents using custom exceptions.
- **Concurrent Processing:** Uses Java concurrency utilities to process requests asynchronously.
- **Database Integration:** Uses JDBC and MySQL for database persistence.
- **Bounded Queue:** Uses an ArrayBlockingQueue with a maximum capacity of 100 requests.

## 3. Technologies Used

| Technology | Purpose |
|---|---|
| Java 17 | Application development |
| OOP | Object-oriented design |
| Collections Framework | Managing agents, skills, and requests |
| Java Streams | Filtering and analytics |
| JDBC | Database connectivity |
| MySQL | Data persistence |
| Maven | Dependency management and build |
| Multithreading | Concurrent request processing |
| ExecutorService | Managing worker threads |
| CompletableFuture | Asynchronous operations |
| BlockingQueue | Request queue management |
| ScheduledExecutorService | Periodic SLA monitoring |

## 4. Project Architecture

The project follows a layered structure.

```text
QueueFlow/
│
├── src/
│   ├── Main.java
│   │
│   ├── entity/
│   │   ├── Agent.java
│   │   ├── AgentSkill.java
│   │   ├── CallRequest.java
│   │   ├── ChatRequest.java
│   │   ├── Customer.java
│   │   ├── EmailRequest.java
│   │   ├── Request.java
│   │   ├── RoutingDecision.java
│   │   └── Skill.java
│   │
│   ├── dao/
│   │   ├── IQueueFlowService.java
│   │   ├── InMemoryQueueFlowService.java
│   │   └── QueueFlowServiceImpl.java
│   │
│   ├── analytics/
│   │   ├── QueueAnalytics.java
│   │   └── SkillWaitSummary.java
│   │
│   ├── exception/
│   │   ├── AgentNotFoundException.java
│   │   └── NoAgentsAvailableException.java
│   │
│   ├── stream/
│   │   ├── QueueFlowPipeline.java
│   │   └── RequestProducer.java
│   │
│   └── util/
│       ├── DBConnection.java
│       └── PropertyUtil.java
│
├── test/
│   ├── Sprint3AcceptanceTest.java
│   └── Sprint4PropertyUtilTest.java
│
├── QueueFlow_Setup.sql
├── QueueFlow_Practice.sql
├── db.properties.example
├── pom.xml
└── README.md
```

## 5. Module Explanation

### Entity Layer
Contains the model classes representing agents, customers, skills, requests, and routing decisions.

### DAO Layer
Contains the service interface and its implementations.

- `IQueueFlowService`: Defines the operations supported by QueueFlow.
- `InMemoryQueueFlowService`: Implements request and agent management using Java collections.
- `QueueFlowServiceImpl`: Provides the JDBC-based database implementation.

### Analytics Layer
Provides queue-related analytics, including:
- Available agents.
- Queue depth by skill.
- SLA-breaching requests.
- Skills with the highest average waiting time.

### Exception Layer
Contains custom exceptions:
- `AgentNotFoundException`
- `NoAgentsAvailableException`

### Stream Layer
Handles asynchronous request generation, concurrent request processing, notifications, and scheduled SLA monitoring.

### Utility Layer
Manages database connectivity and external database configuration.

## 6. Request Routing Workflow

1. Register support skills.
2. Register agents and assign their skills.
3. Update agent availability.
4. Submit customer requests.
5. Identify the request's required skill and priority.
6. Find a suitable available agent.
7. Assign the request and record the routing decision.
8. Complete the request and release the agent.
9. Monitor waiting time and escalate SLA-breaching requests.
10. Generate analytics for queue monitoring.

## 7. Database Design

The MySQL database is named `QueueFlowDB`.

It contains six tables:

| Table | Description |
|---|---|
| Agent | Stores support agent information |
| Skill | Stores available support skills |
| AgentSkill | Maps agents to their skills and proficiency |
| Customer | Stores customer information |
| Request | Stores customer support requests |
| RoutingDecision | Records request assignment details |

The database setup script creates the tables and inserts sample data, including 200 customer requests.

## 8. Setup and Installation

### Prerequisites

- JDK 17 or later
- MySQL 8.0 or later
- Maven
- VS Code or IntelliJ IDEA

### Step 1: Clone the repository

```bash
git clone YOUR_GITHUB_REPOSITORY_URL
cd QueueFlow
```

### Step 2: Set up the database

Open MySQL Workbench and execute:

```sql
SOURCE QueueFlow_Setup.sql;
```

### Step 3: Configure database properties

Copy `db.properties.example` and create a file named `db.properties`.

Update the values:

```properties
hostname=localhost
port=3306
database=QueueFlowDB
username=root
password=YOUR_MYSQL_PASSWORD
```

Keep your actual database password private. Do not commit `db.properties` to GitHub.

### Step 4: Build the project

```bash
mvn clean package
```

### Step 5: Run the application

The included `Main.java` demonstrates the in-memory implementation.

After building with Maven, run:

```bash
java -cp target/classes Main
```

The main demonstration does not require a live MySQL connection. The JDBC implementation is available separately through `QueueFlowServiceImpl`.

## 9. Important Java Concepts Demonstrated

- Encapsulation and inheritance
- Abstraction through interfaces
- Polymorphism
- ArrayList, HashMap, HashSet
- Java Stream API
- Lambda expressions
- Comparator and sorting
- Custom checked exceptions
- JDBC and SQL operations
- Transaction management
- Multithreading and synchronization
- ExecutorService and CompletableFuture
- BlockingQueue and Semaphore
- AtomicInteger and AtomicLong
- ScheduledExecutorService


## 10. Conclusion

QueueFlow demonstrates how Java, OOP, JDBC, MySQL, collections, streams, and concurrency can be combined to build an intelligent customer support request management system.

The project focuses on efficient request routing, agent utilization, SLA monitoring, and concurrent processing.
