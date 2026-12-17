package entity;

import java.time.LocalDateTime;

public class EmailRequest extends Request {

    public EmailRequest() {
        super();
    }

    public EmailRequest(int requestId, int customerId,
                        int requiredSkillId, String priority,
                        LocalDateTime receivedAt, String status) {
        super(requestId, customerId, requiredSkillId, priority, "Email",
                receivedAt, status);
    }

    @Override
    public int getRoutingWeight() {
        return 1;
    }
}
