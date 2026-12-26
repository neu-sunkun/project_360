package com.uobkh.workflowplatform.groupvoting;

import org.flowable.task.service.delegate.*;
import org.springframework.stereotype.Component;

@Component("groupVotingTaskListener")
public class GroupVotingTaskListener implements TaskListener {
    private final GroupVotingService voting;
    public GroupVotingTaskListener(GroupVotingService voting) { this.voting = voting; }
    @Override public void notify(DelegateTask task) { voting.created(task); }
}
