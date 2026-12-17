
package dao;

import java.util.List;
import java.util.Map;

import entity.Agent;
import entity.Request;
import entity.RoutingDecision;
import entity.Skill;
import exception.AgentNotFoundException;
import exception.NoAgentsAvailableException;

public interface IQueueFlowService {

    long DEFAULT_SLA_TARGET_SECONDS = 30;

    void addSkill(Skill skill);                //accepts skill objects

    void RegisterAgent(Agent agent, List<Integer> skillIds);

    void UpdateAgentAvailability(int agentId, String status)
            throws AgentNotFoundException;

    Request SubmitRequest(int customerId, int requiredSkillId,
                          String priority, String channel);

    Agent RouteRequest(int requestId)
            throws NoAgentsAvailableException;

    void AssignAgent(int requestId, int agentId)
            throws AgentNotFoundException, NoAgentsAvailableException;

    void CompleteRequest(int requestId)
            throws AgentNotFoundException;

    void EscalateRequest(int requestId, String reason);

    void PauseAgent(int agentId, String reason)
            throws AgentNotFoundException;

    List<Agent> getAgents();                    //6 methods for retrieving information.

    List<Request> getRequests();

    List<Skill> getSkills();

    List<RoutingDecision> getDecisions();

    Map<Integer, String> getPauseReasons();
}
