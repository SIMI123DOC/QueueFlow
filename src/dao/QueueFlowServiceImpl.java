package dao;

import entity.Agent;
import entity.CallRequest;
import entity.ChatRequest;
import entity.EmailRequest;
import entity.Request;
import entity.RoutingDecision;
import entity.Skill;
import exception.AgentNotFoundException;
import exception.NoAgentsAvailableException;
import util.DBConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class QueueFlowServiceImpl implements IQueueFlowService {

    public static final long DEFAULT_SLA_TARGET_SECONDS =
            IQueueFlowService.DEFAULT_SLA_TARGET_SECONDS;

    private static final Object CONNECTION_LOCK = new Object();
    private static final Map<Integer, String> PAUSE_REASONS = new HashMap<>();

    private static Connection connection;

    public QueueFlowServiceImpl() {
        try {
            connection = DBConnection.getConnection();
        } catch (SQLException e) {
            throw databaseError("connect to the database", e);
        }
    }

    public void addSkill(Skill skill) {
        Objects.requireNonNull(skill, "Skill cannot be null");
        synchronized (CONNECTION_LOCK) {
            try (PreparedStatement select = connection.prepareStatement(
                    "SELECT SkillID FROM Skill WHERE SkillID = ?")) {
                select.setInt(1, skill.getSkillId());
                try (ResultSet result = select.executeQuery()) {
                    if (result.next()) {
                        return;
                    }
                }
            } catch (SQLException e) {
                throw databaseError("check skill", e);
            }

            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO Skill (SkillID, SkillName) VALUES (?, ?)")) {
                insert.setInt(1, skill.getSkillId());
                insert.setString(2, skill.getSkillName());
                insert.executeUpdate();
            } catch (SQLException e) {
                throw databaseError("add skill", e);
            }
        }
    }

    @Override
    public void RegisterAgent(Agent agent, List<Integer> skillIds) {
        Objects.requireNonNull(agent, "Agent cannot be null");
        List<Integer> requestedSkillIds = skillIds == null
                ? Collections.emptyList() : skillIds;

        synchronized (CONNECTION_LOCK) {
            inTransaction("register agent", () -> {
                try (PreparedStatement statement =
                        connection.prepareStatement(
                                "SELECT AgentID FROM Agent WHERE AgentID = ?")) {
                    statement.setInt(1, agent.getAgentId());
                    try (ResultSet result = statement.executeQuery()) {
                        if (result.next()) {
                            throw new IllegalArgumentException(
                                    "Agent already registered.");
                        }
                    }
                }

                for (Integer skillId : requestedSkillIds) {
                    if (skillId == null) {
                        continue;
                    }
                    try (PreparedStatement statement =
                            connection.prepareStatement(
                                    "SELECT SkillID FROM Skill "
                                            + "WHERE SkillID = ?")) {
                        statement.setInt(1, skillId);
                        try (ResultSet result = statement.executeQuery()) {
                            if (!result.next()) {
                                throw new IllegalArgumentException(
                                        "Skill ID " + skillId
                                                + " does not exist.");
                            }
                        }
                    }
                }

                try (PreparedStatement insertAgent =
                        connection.prepareStatement(
                                "INSERT INTO Agent "
                                        + "(AgentID, FirstName, LastName, Status) "
                                        + "VALUES (?, ?, ?, ?)")) {
                    insertAgent.setInt(1, agent.getAgentId());
                    insertAgent.setString(2, agent.getFirstName());
                    insertAgent.setString(3, agent.getLastName());
                    insertAgent.setString(4, agent.getStatus());
                    insertAgent.executeUpdate();
                }

                try (PreparedStatement insertSkill =
                        connection.prepareStatement(
                                "INSERT INTO AgentSkill "
                                        + "(AgentID, SkillID, ProficiencyLevel) "
                                        + "VALUES (?, ?, ?)")) {
                    for (Integer skillId : requestedSkillIds) {
                        if (skillId == null) {
                            continue;
                        }
                        insertSkill.setInt(1, agent.getAgentId());
                        insertSkill.setInt(2, skillId);
                        insertSkill.setInt(3, 3);
                        insertSkill.addBatch();
                    }
                    insertSkill.executeBatch();
                }
                return null;
            });
        }
    }

    @Override
    public void UpdateAgentAvailability(int agentId, String status)
            throws AgentNotFoundException {
        if (status == null
                || !(status.equalsIgnoreCase("Available")
                || status.equalsIgnoreCase("Busy")
                || status.equalsIgnoreCase("Offline"))) {
            throw new IllegalArgumentException("Invalid agent status.");
        }

        synchronized (CONNECTION_LOCK) {
            Agent agent = findAgent(agentId, false);
            if (agent == null) {
                throw new AgentNotFoundException(
                        "Agent " + agentId + " was not found.");
            }
            if ("Available".equalsIgnoreCase(status)
                    && hasActiveAssignment(agentId)) {
                throw new IllegalStateException(
                        "An agent with an active request cannot be marked Available.");
            }

            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE Agent SET Status = ? WHERE AgentID = ?")) {
                update.setString(1, status);
                update.setInt(2, agentId);
                update.executeUpdate();
            } catch (SQLException e) {
                throw databaseError("update agent availability", e);
            }

            if (!"Offline".equalsIgnoreCase(status)) {
                PAUSE_REASONS.remove(agentId);
            }
        }
    }

    @Override
    public Request SubmitRequest(int customerId, int requiredSkillId,
                                 String priority, String channel) {
        synchronized (CONNECTION_LOCK) {
            if (!skillExists(requiredSkillId)) {
                throw new IllegalArgumentException(
                        "Skill ID " + requiredSkillId + " does not exist.");
            }
            if (priority == null
                    || !(priority.equalsIgnoreCase("High")
                    || priority.equalsIgnoreCase("Medium")
                    || priority.equalsIgnoreCase("Low"))) {
                throw new IllegalArgumentException("Invalid priority.");
            }
            if (channel == null
                    || !(channel.equalsIgnoreCase("Call")
                    || channel.equalsIgnoreCase("Chat"))) {
                throw new IllegalArgumentException(
                        "Invalid request channel.");
            }

            LocalDateTime receivedAt = LocalDateTime.now();
            String sql = "INSERT INTO Request "
                    + "(CustomerID, RequiredSkillID, Priority, Channel, "
                    + "ReceivedAt, Status) VALUES (?, ?, ?, ?, ?, ?)";
            try (PreparedStatement insert = connection.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS)) {
                insert.setInt(1, customerId);
                insert.setInt(2, requiredSkillId);
                insert.setString(3, priority);
                insert.setString(4, channel);
                insert.setTimestamp(5, Timestamp.valueOf(receivedAt));
                insert.setString(6, "Queued");
                insert.executeUpdate();
                try (ResultSet keys = insert.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException(
                                "Database did not return a request ID.");
                    }
                    return createRequest(keys.getInt(1), customerId,
                            requiredSkillId, priority, channel, receivedAt,
                            "Queued");
                }
            } catch (SQLException e) {
                throw databaseError("submit request", e);
            }
        }
    }

    @Override
    public Agent RouteRequest(int requestId)
            throws NoAgentsAvailableException {
        synchronized (CONNECTION_LOCK) {
            try {
                return inTransaction("route request", () -> {
                    Request request = findRequest(requestId, true);
                    if (request == null) {
                        throw new IllegalArgumentException(
                                "Request " + requestId + " was not found.");
                    }
                    if (!isRoutable(request)) {
                        throw new IllegalArgumentException(
                                "Only queued or escalated requests can be routed.");
                    }
                    Agent agent = findBestAgent(
                            request.getRequiredSkillId());
                    if (agent == null) {
                        throw new NoAvailableAgentException();
                    }
                    assignWithinTransaction(request, agent);
                    return agent;
                });
            } catch (NoAvailableAgentException e) {
                throw new NoAgentsAvailableException(
                        "No available agent has the required skill.");
            }
        }
    }

    @Override
    public void AssignAgent(int requestId, int agentId)
            throws AgentNotFoundException, NoAgentsAvailableException {
        synchronized (CONNECTION_LOCK) {
            try {
                inTransaction("assign agent", () -> {
                    Request request = findRequest(requestId, true);
                    if (request == null) {
                        throw new IllegalArgumentException(
                                "Request " + requestId + " was not found.");
                    }
                    if (!isRoutable(request)) {
                        throw new IllegalArgumentException(
                                "Only queued or escalated requests can be assigned.");
                    }
                    Agent agent = findAgent(agentId, true);
                    if (agent == null) {
                        throw new MissingAgentException();
                    }
                    if (!"Available".equalsIgnoreCase(agent.getStatus())
                            || hasActiveAssignment(agentId)) {
                        throw new NoAvailableAgentException();
                    }
                    if (!agentHasSkill(agentId,
                            request.getRequiredSkillId())) {
                        throw new NoAvailableAgentException(
                                "Agent does not have the required skill.");
                    }
                    assignWithinTransaction(request, agent);
                    return null;
                });
            } catch (MissingAgentException e) {
                throw new AgentNotFoundException(
                        "Agent " + agentId + " was not found.");
            } catch (NoAvailableAgentException e) {
                throw new NoAgentsAvailableException(e.getMessage());
            }
        }
    }

    @Override
    public void CompleteRequest(int requestId)
            throws AgentNotFoundException {
        synchronized (CONNECTION_LOCK) {
            try {
                inTransaction("complete request", () -> {
                    Request request = findRequest(requestId, true);
                    if (request == null) {
                        throw new IllegalArgumentException(
                                "Request " + requestId + " was not found.");
                    }
                    if (!"Assigned".equalsIgnoreCase(request.getStatus())) {
                        throw new IllegalArgumentException(
                                "Only assigned requests can be completed.");
                    }

                    RoutingDecision decision = findLatestDecision(requestId);
                    if (decision == null) {
                        throw new IllegalStateException(
                                "No routing decision found for this request.");
                    }
                    Agent agent = findAgent(decision.getAgentId(), true);
                    if (agent == null) {
                        throw new MissingAgentException();
                    }

                    try (PreparedStatement updateRequest =
                            connection.prepareStatement(
                                    "UPDATE Request SET Status = ? "
                                            + "WHERE RequestID = ? "
                                            + "AND Status = ?")) {
                        updateRequest.setString(1, "Resolved");
                        updateRequest.setInt(2, requestId);
                        updateRequest.setString(3, "Assigned");
                        if (updateRequest.executeUpdate() != 1) {
                            throw new IllegalStateException(
                                    "Request status changed during completion.");
                        }
                    }
                    try (PreparedStatement updateAgent =
                            connection.prepareStatement(
                                    "UPDATE Agent SET Status = ? "
                                            + "WHERE AgentID = ?")) {
                        updateAgent.setString(1, "Available");
                        updateAgent.setInt(2, agent.getAgentId());
                        updateAgent.executeUpdate();
                    }
                    return null;
                });
            } catch (MissingAgentException e) {
                throw new AgentNotFoundException(
                        "Agent for request " + requestId + " was not found.");
            }
        }
    }

    @Override
    public void EscalateRequest(int requestId, String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Escalation reason cannot be empty.");
        }
        synchronized (CONNECTION_LOCK) {
            Request request = findRequest(requestId, false);
            if (request == null) {
                throw new IllegalArgumentException(
                        "Request " + requestId + " was not found.");
            }
            if ("Escalated".equalsIgnoreCase(request.getStatus())) {
                return;
            }
            if (!"Queued".equalsIgnoreCase(request.getStatus())
                    || Duration.between(request.getReceivedAt(),
                            LocalDateTime.now()).compareTo(
                                    Duration.ofSeconds(
                                            DEFAULT_SLA_TARGET_SECONDS)) <= 0) {
                throw new IllegalArgumentException(
                        "Only queued requests that exceeded the SLA can be escalated.");
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE Request SET Priority = ?, Status = ? "
                            + "WHERE RequestID = ? AND Status = ?")) {
                update.setString(1, "High");
                update.setString(2, "Escalated");
                update.setInt(3, requestId);
                update.setString(4, "Queued");
                if (update.executeUpdate() != 1) {
                    throw new IllegalArgumentException(
                            "Request status changed before escalation.");
                }
            } catch (SQLException e) {
                throw databaseError("escalate request", e);
            }
            System.out.println(
                    "Request " + requestId + " escalated. Reason: " + reason);
        }
    }

    @Override
    public void PauseAgent(int agentId, String reason)
            throws AgentNotFoundException {
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Pause reason cannot be empty.");
        }
        synchronized (CONNECTION_LOCK) {
            Agent agent = findAgent(agentId, false);
            if (agent == null) {
                throw new AgentNotFoundException(
                        "Agent " + agentId + " was not found.");
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE Agent SET Status = ? WHERE AgentID = ?")) {
                update.setString(1, "Offline");
                update.setInt(2, agentId);
                update.executeUpdate();
                PAUSE_REASONS.put(agentId, reason);
            } catch (SQLException e) {
                throw databaseError("pause agent", e);
            }
        }
    }

    public List<Agent> getAgents() {
        synchronized (CONNECTION_LOCK) {
            List<Agent> agents = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT AgentID, FirstName, LastName, Status "
                            + "FROM Agent ORDER BY AgentID");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    agents.add(mapAgent(result));
                }
                return agents;
            } catch (SQLException e) {
                throw databaseError("read agents", e);
            }
        }
    }

    public List<Request> getRequests() {
        synchronized (CONNECTION_LOCK) {
            List<Request> requests = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT RequestID, CustomerID, RequiredSkillID, Priority, "
                            + "Channel, ReceivedAt, Status FROM Request "
                            + "ORDER BY RequestID");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    requests.add(mapRequest(result));
                }
                return requests;
            } catch (SQLException e) {
                throw databaseError("read requests", e);
            }
        }
    }

    public List<Skill> getSkills() {
        synchronized (CONNECTION_LOCK) {
            List<Skill> skills = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT SkillID, SkillName FROM Skill ORDER BY SkillID");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    skills.add(new Skill(result.getInt("SkillID"),
                            result.getString("SkillName")));
                }
                return skills;
            } catch (SQLException e) {
                throw databaseError("read skills", e);
            }
        }
    }

    public List<RoutingDecision> getDecisions() {
        synchronized (CONNECTION_LOCK) {
            List<RoutingDecision> decisions = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT DecisionID, RequestID, AgentID, RoutedAt, "
                            + "WaitSeconds FROM RoutingDecision "
                            + "ORDER BY DecisionID");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    decisions.add(mapDecision(result));
                }
                return decisions;
            } catch (SQLException e) {
                throw databaseError("read routing decisions", e);
            }
        }
    }

    public Map<Integer, String> getPauseReasons() {
        synchronized (CONNECTION_LOCK) {
            return new HashMap<>(PAUSE_REASONS);
        }
    }
                                     //Entire flow 

    private static Agent findBestAgent(int skillId) throws SQLException {
        String sql = "SELECT A.AgentID, A.FirstName, A.LastName, A.Status "
                + "FROM Agent A JOIN AgentSkill ASk "
                + "ON A.AgentID = ASk.AgentID "
                + "WHERE A.Status = ? AND ASk.SkillID = ? "
                + "AND NOT EXISTS (SELECT 1 FROM RoutingDecision RD "
                + "JOIN Request R ON R.RequestID = RD.RequestID "
                + "WHERE RD.AgentID = A.AgentID AND R.Status = ?) "
                + "ORDER BY ASk.ProficiencyLevel DESC, A.AgentID ASC "
                + "LIMIT 1 FOR UPDATE";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, "Available");
            statement.setInt(2, skillId);
            statement.setString(3, "Assigned");
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? mapAgent(result) : null;
            }
        }
    }

    private static void assignWithinTransaction(
            Request request, Agent agent) throws SQLException {
        LocalDateTime routedAt = LocalDateTime.now();
        int waitSeconds = (int) Math.max(0,
                Duration.between(request.getReceivedAt(), routedAt)
                        .getSeconds());

        try (PreparedStatement updateRequest = connection.prepareStatement(
                "UPDATE Request SET Status = ? WHERE RequestID = ? "
                        + "AND Status IN (?, ?)")) {
            updateRequest.setString(1, "Assigned");
            updateRequest.setInt(2, request.getRequestId());
            updateRequest.setString(3, "Queued");
            updateRequest.setString(4, "Escalated");
            if (updateRequest.executeUpdate() != 1) {
                throw new IllegalArgumentException(
                        "Request is no longer available for assignment.");
            }
        }
        try (PreparedStatement updateAgent = connection.prepareStatement(
                "UPDATE Agent SET Status = ? WHERE AgentID = ? "
                        + "AND Status = ?")) {
            updateAgent.setString(1, "Busy");
            updateAgent.setInt(2, agent.getAgentId());
            updateAgent.setString(3, "Available");
            if (updateAgent.executeUpdate() != 1) {
                throw new NoAvailableAgentException();
            }
        }
        try (PreparedStatement insertDecision = connection.prepareStatement(
                "INSERT INTO RoutingDecision "
                        + "(RequestID, AgentID, RoutedAt, WaitSeconds) "
                        + "VALUES (?, ?, ?, ?)")) {
            insertDecision.setInt(1, request.getRequestId());
            insertDecision.setInt(2, agent.getAgentId());
            insertDecision.setTimestamp(3, Timestamp.valueOf(routedAt));
            insertDecision.setInt(4, waitSeconds);
            insertDecision.executeUpdate();
        }
    }

    private static Request findRequest(int requestId, boolean forUpdate) {
        String sql = "SELECT RequestID, CustomerID, RequiredSkillID, "
                + "Priority, Channel, ReceivedAt, Status FROM Request "
                + "WHERE RequestID = ?" + (forUpdate ? " FOR UPDATE" : "");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, requestId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? mapRequest(result) : null;
            }
        } catch (SQLException e) {
            throw databaseError("find request", e);
        }
    }

    private static Agent findAgent(int agentId, boolean forUpdate) {
        String sql = "SELECT AgentID, FirstName, LastName, Status FROM Agent "
                + "WHERE AgentID = ?" + (forUpdate ? " FOR UPDATE" : "");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, agentId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? mapAgent(result) : null;
            }
        } catch (SQLException e) {
            throw databaseError("find agent", e);
        }
    }

    private static RoutingDecision findLatestDecision(int requestId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT DecisionID, RequestID, AgentID, RoutedAt, "
                        + "WaitSeconds FROM RoutingDecision "
                        + "WHERE RequestID = ? ORDER BY DecisionID DESC "
                        + "LIMIT 1")) {
            statement.setInt(1, requestId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? mapDecision(result) : null;
            }
        }
    }

    private static boolean hasActiveAssignment(int agentId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM RoutingDecision RD "
                        + "JOIN Request R ON R.RequestID = RD.RequestID "
                        + "WHERE RD.AgentID = ? AND R.Status = ? LIMIT 1")) {
            statement.setInt(1, agentId);
            statement.setString(2, "Assigned");
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException e) {
            throw databaseError("check active assignment", e);
        }
    }

    private static boolean agentHasSkill(int agentId, int skillId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM AgentSkill "
                        + "WHERE AgentID = ? AND SkillID = ? LIMIT 1")) {
            statement.setInt(1, agentId);
            statement.setInt(2, skillId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    private static boolean skillExists(int skillId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM Skill WHERE SkillID = ?")) {
            statement.setInt(1, skillId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException e) {
            throw databaseError("check skill", e);
        }
    }

    private static <T> T inTransaction(
            String operation, SqlOperation<T> work) {
        boolean originalAutoCommit;
        try {
            originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            throw databaseError("start " + operation, e);
        }

        RuntimeException failure = null;
        try {
            T result = work.execute();
            connection.commit();
            return result;
        } catch (SQLException e) {
            rollback(e);
            failure = databaseError(operation, e);
            throw failure;
        } catch (RuntimeException e) {
            rollback(e);
            failure = e;
            throw e;
        } finally {
            try {
                connection.setAutoCommit(originalAutoCommit);
            } catch (SQLException e) {
                if (failure == null) {
                    throw databaseError("restore connection state after "
                            + operation, e);
                }
                failure.addSuppressed(e);
            }
        }
    }

    private static void rollback(Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    private static Agent mapAgent(ResultSet result) throws SQLException {
        return new Agent(result.getInt("AgentID"),
                result.getString("FirstName"),
                result.getString("LastName"),
                result.getString("Status"));
    }

    private static Request mapRequest(ResultSet result) throws SQLException {
        Timestamp receivedAt = result.getTimestamp("ReceivedAt");
        return createRequest(result.getInt("RequestID"),
                result.getInt("CustomerID"),
                result.getInt("RequiredSkillID"),
                result.getString("Priority"),
                result.getString("Channel"),
                receivedAt.toLocalDateTime(),
                result.getString("Status"));
    }

    private static Request createRequest(
            int requestId, int customerId, int skillId, String priority,
            String channel, LocalDateTime receivedAt, String status) {
        if ("Call".equalsIgnoreCase(channel)) {
            return new CallRequest(requestId, customerId, skillId, priority,
                    receivedAt, status);
        }
        if ("Chat".equalsIgnoreCase(channel)) {
            return new ChatRequest(requestId, customerId, skillId, priority,
                    receivedAt, status);
        }
        if ("Email".equalsIgnoreCase(channel)) {
            return new EmailRequest(requestId, customerId, skillId, priority,
                    receivedAt, status);
        }
        throw new IllegalStateException(
                "Unsupported request channel in database: " + channel);
    }

    private static RoutingDecision mapDecision(ResultSet result)
            throws SQLException {
        return new RoutingDecision(result.getInt("DecisionID"),
                result.getInt("RequestID"),
                result.getInt("AgentID"),
                result.getTimestamp("RoutedAt").toLocalDateTime(),
                result.getInt("WaitSeconds"));
    }

    private static boolean isRoutable(Request request) {
        return "Queued".equalsIgnoreCase(request.getStatus())
                || "Escalated".equalsIgnoreCase(request.getStatus());
    }

    private static IllegalStateException databaseError(
            String operation, SQLException cause) {
        return new IllegalStateException(
                "Could not " + operation + ": " + cause.getMessage(), cause);
    }

    @FunctionalInterface
    private interface SqlOperation<T> {
        T execute() throws SQLException;
    }

    private static final class NoAvailableAgentException
            extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private NoAvailableAgentException() {
            super("Selected agent is not available.");
        }

        private NoAvailableAgentException(String message) {
            super(message);
        }
    }

    private static final class MissingAgentException
            extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
