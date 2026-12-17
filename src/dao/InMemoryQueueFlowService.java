package dao;

import entity.Agent;
import entity.AgentSkill;
import entity.CallRequest;
import entity.ChatRequest;
import entity.Request;
import entity.RoutingDecision;
import entity.Skill;
import exception.AgentNotFoundException;
import exception.NoAgentsAvailableException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class InMemoryQueueFlowService implements IQueueFlowService {

    public static final long DEFAULT_SLA_TARGET_SECONDS =
            IQueueFlowService.DEFAULT_SLA_TARGET_SECONDS;

    private final List<Agent> agents = new ArrayList<>();
    private final List<Skill> skills = new ArrayList<>();
    private final List<AgentSkill> mappings = new ArrayList<>();
    private final List<Request> requests = new ArrayList<>();
    private final List<RoutingDecision> decisions = new ArrayList<>();
    private final Map<Integer, String> pauseReasons = new HashMap<>();
    private final Set<Integer> activeRequestIds = new HashSet<>();

    private final AtomicInteger requestIds = new AtomicInteger(1);
    private final AtomicInteger mappingIds = new AtomicInteger(1);
    private final AtomicInteger decisionIds = new AtomicInteger(1);

    @Override
    public synchronized void addSkill(Skill skill) {
        Objects.requireNonNull(skill, "Skill cannot be null");
        boolean exists = skills.stream()
                .anyMatch(existing -> existing.getSkillId()
                        == skill.getSkillId());
        if (!exists) {
            skills.add(skill);
        }
    }

    @Override
    public synchronized void RegisterAgent(Agent agent, List<Integer> skillIds) {
        Objects.requireNonNull(agent, "Agent cannot be null");
        List<Integer> requestedSkillIds = skillIds == null
                ? Collections.emptyList() : skillIds;

        if (agents.stream().anyMatch(existing ->
                existing.getAgentId() == agent.getAgentId())) {
            throw new IllegalArgumentException("Agent already registered.");
        }
        for (Integer skillId : requestedSkillIds) {
            if (skillId != null && skills.stream().noneMatch(skill ->
                    skill.getSkillId() == skillId)) {
                throw new IllegalArgumentException(
                        "Skill ID " + skillId + " does not exist.");
            }
        }

        agents.add(agent);
        for (Integer skillId : requestedSkillIds) {
            if (skillId != null) {
                mappings.add(new AgentSkill(mappingIds.getAndIncrement(),
                        agent.getAgentId(), skillId, 3));
            }
        }
    }

    @Override
    public synchronized void UpdateAgentAvailability(int agentId, String status)
            throws AgentNotFoundException {
        Agent agent = findAgent(agentId);
        if (status == null
                || !(status.equalsIgnoreCase("Available")
                || status.equalsIgnoreCase("Busy")
                || status.equalsIgnoreCase("Offline"))) {
            throw new IllegalArgumentException("Invalid agent status.");
        }
        if ("Available".equalsIgnoreCase(status)
                && hasActiveAssignment(agentId)) {
            throw new IllegalStateException(
                    "An agent with an active request cannot be marked Available.");
        }
        agent.setStatus(status);
        if (!"Offline".equalsIgnoreCase(status)) {
            pauseReasons.remove(agentId);
        }
    }

    @Override
    public synchronized Request SubmitRequest(
            int customerId, int requiredSkillId, String priority,
            String channel) {
        if (skills.stream().noneMatch(skill ->
                skill.getSkillId() == requiredSkillId)) {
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
            throw new IllegalArgumentException("Invalid request channel.");
        }

        int requestId = requestIds.getAndIncrement();
        LocalDateTime receivedAt = LocalDateTime.now();
        Request request = channel.equalsIgnoreCase("Call")
                ? new CallRequest(requestId, customerId, requiredSkillId,
                        priority, receivedAt, "Queued")
                : new ChatRequest(requestId, customerId, requiredSkillId,
                        priority, receivedAt, "Queued");
        requests.add(request);
        return request;
    }

    @Override
    public synchronized Agent RouteRequest(int requestId)
            throws NoAgentsAvailableException {
        Request request = findRequest(requestId);
        if (!isRoutable(request)) {
            throw new IllegalArgumentException(
                    "Only queued or escalated requests can be routed.");
        }

        Agent bestAgent = agents.stream()
                .filter(agent -> "Available".equalsIgnoreCase(
                        agent.getStatus()))
                .filter(agent -> !hasActiveAssignment(agent.getAgentId()))
                .filter(agent -> mappings.stream().anyMatch(mapping ->
                        mapping.getAgentId() == agent.getAgentId()
                                && mapping.getSkillId()
                                == request.getRequiredSkillId()))
                .max(Comparator
                        .comparingInt((Agent agent) -> mappings.stream()
                                .filter(mapping ->
                                        mapping.getAgentId()
                                                == agent.getAgentId()
                                        && mapping.getSkillId()
                                                == request.getRequiredSkillId())
                                .mapToInt(AgentSkill::getProficiencyLevel)
                                .max().orElse(0))
                        .thenComparingInt(agent -> -agent.getAgentId()))
                .orElseThrow(() -> new NoAgentsAvailableException(
                        "No available agent has the required skill."));

        assignInternally(request, bestAgent);
        return bestAgent;
    }

    @Override
    public synchronized void AssignAgent(int requestId, int agentId)
            throws AgentNotFoundException, NoAgentsAvailableException {
        Request request = findRequest(requestId);
        Agent agent = findAgent(agentId);
        if (!isRoutable(request)) {
            throw new IllegalArgumentException(
                    "Only queued or escalated requests can be assigned.");
        }
        if (!"Available".equalsIgnoreCase(agent.getStatus())
                || hasActiveAssignment(agentId)) {
            throw new NoAgentsAvailableException(
                    "Selected agent is not available.");
        }
        boolean hasSkill = mappings.stream().anyMatch(mapping ->
                mapping.getAgentId() == agentId
                        && mapping.getSkillId()
                        == request.getRequiredSkillId());
        if (!hasSkill) {
            throw new NoAgentsAvailableException(
                    "Agent does not have the required skill.");
        }
        assignInternally(request, agent);
    }

    @Override
    public synchronized void CompleteRequest(int requestId)
            throws AgentNotFoundException {
        Request request = findRequest(requestId);
        if (!"Assigned".equalsIgnoreCase(request.getStatus())
                || !activeRequestIds.contains(requestId)) {
            throw new IllegalArgumentException(
                    "Only assigned requests can be completed.");
        }
        RoutingDecision decision = decisions.stream()
                .filter(item -> item.getRequestId() == requestId)
                .max(Comparator.comparingInt(
                        RoutingDecision::getDecisionId))
                .orElseThrow(() -> new IllegalStateException(
                        "No routing decision found for this request."));
        Agent agent = findAgent(decision.getAgentId());
        request.setStatus("Resolved");
        activeRequestIds.remove(requestId);
        agent.setStatus("Available");
    }

    @Override
    public synchronized void EscalateRequest(int requestId, String reason) {
        Request request = findRequest(requestId);
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Escalation reason cannot be empty.");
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
        request.setPriority("High");
        request.setStatus("Escalated");
        System.out.println("Request " + requestId
                + " escalated. Reason: " + reason);
    }

    @Override
    public synchronized void PauseAgent(int agentId, String reason)
            throws AgentNotFoundException {
        Agent agent = findAgent(agentId);
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Pause reason cannot be empty.");
        }
        agent.setStatus("Offline");
        pauseReasons.put(agentId, reason);
    }

    private void assignInternally(Request request, Agent agent) {
        if (!activeRequestIds.add(request.getRequestId())) {
            throw new IllegalStateException(
                    "Request already has an active assignment.");
        }
        agent.setStatus("Busy");
        request.setStatus("Assigned");
        LocalDateTime routedAt = LocalDateTime.now();
        int waitSeconds = (int) Math.max(0,
                Duration.between(request.getReceivedAt(), routedAt)
                        .getSeconds());
        decisions.add(new RoutingDecision(decisionIds.getAndIncrement(),
                request.getRequestId(), agent.getAgentId(), routedAt,
                waitSeconds));
    }

    private Agent findAgent(int id) throws AgentNotFoundException {
        return agents.stream().filter(agent -> agent.getAgentId() == id)
                .findFirst().orElseThrow(() -> new AgentNotFoundException(
                        "Agent " + id + " was not found."));
    }

    private Request findRequest(int id) {
        return requests.stream()
                .filter(request -> request.getRequestId() == id)
                .findFirst().orElseThrow(() -> new IllegalArgumentException(
                        "Request " + id + " was not found."));
    }

    private boolean hasActiveAssignment(int agentId) {
        return decisions.stream().anyMatch(decision ->
                decision.getAgentId() == agentId
                        && activeRequestIds.contains(
                                decision.getRequestId()));
    }

    private boolean isRoutable(Request request) {
        String status = request.getStatus();
        return !activeRequestIds.contains(request.getRequestId())
                && ("Queued".equalsIgnoreCase(status)
                || "Escalated".equalsIgnoreCase(status));
    }

    @Override
    public synchronized List<Agent> getAgents() {
        return new ArrayList<>(agents);
    }

    @Override
    public synchronized List<Request> getRequests() {
        return new ArrayList<>(requests);
    }

    @Override
    public synchronized List<Skill> getSkills() {
        return new ArrayList<>(skills);
    }

    @Override
    public synchronized List<RoutingDecision> getDecisions() {
        return new ArrayList<>(decisions);
    }

    @Override
    public synchronized Map<Integer, String> getPauseReasons() {
        return new HashMap<>(pauseReasons);
    }
}
