package com.uobkh.workflowplatform.decisiondefinition.application;

import com.uobkh.workflowplatform.expressionsandbox.SandboxRefusal;

import org.flowable.common.engine.impl.el.ExpressionManager;
import org.flowable.dmn.api.DecisionExecutionAuditContainer;
import org.flowable.dmn.api.ExecuteDecisionContext;
import org.flowable.dmn.engine.DmnEngineConfiguration;
import org.flowable.dmn.engine.RuleEngineExecutor;
import org.flowable.dmn.engine.impl.RuleEngineExecutorImpl;
import org.flowable.dmn.engine.impl.el.ELExecutionContext;
import org.flowable.dmn.engine.impl.hitpolicy.AbstractHitPolicy;
import org.flowable.dmn.model.*;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Set;

/** Preserve Flowable evaluation while treating cleared directory selections as empty outputs. */
final class DirectoryRuleEngineExecutor implements RuleEngineExecutor {
    private final DmnEngineConfiguration configuration;
    private final ObjectProvider<DecisionUserOutputs> userOutputs;

    DirectoryRuleEngineExecutor(DmnEngineConfiguration configuration, ObjectProvider<DecisionUserOutputs> userOutputs) {
        this.configuration = configuration;
        this.userOutputs = userOutputs;
    }

    @Override
    public DecisionExecutionAuditContainer execute(Decision decision, ExecuteDecisionContext context) {
        Set<String> directoryColumns = userOutputs.getObject().outputNames(decision.getId());
        // Configuration is fully initialized at execution; no cached decision model is mutated.
        return new RuleEngineExecutorImpl(getHitPolicyBehaviors(), getExpressionManager(), getObjectMapper(), configuration) {
            @Override
            protected Boolean executeInputExpressionEvaluation(RuleInputClauseContainer clause, ELExecutionContext executionContext) {
                var input = clause.getInputClause().getInputExpression();
                return SandboxRefusal.inDecision(decision.getId(), (input == null ? "input" : input.getId())
                                + ":" + clause.getInputEntry().getId(),
                        () -> super.executeInputExpressionEvaluation(clause, executionContext));
            }

            @Override
            protected void composeOutputEntryResult(int ruleNumber, RuleOutputClauseContainer clause,
                                                    HitPolicy hitPolicy, ELExecutionContext executionContext) {
                LiteralExpression entry = clause.getOutputEntry();
                SandboxRefusal.inDecision(decision.getId(), entry.getId(), () -> {
                    if (directoryColumns.contains(clause.getOutputClause().getName())
                            && "null".equals(entry.getText() == null ? null : entry.getText().trim())) {
                        LiteralExpression empty = new LiteralExpression();
                        empty.setId(entry.getId());
                        empty.setText("");
                        empty.setExpressionLanguage(entry.getExpressionLanguage());
                        super.composeOutputEntryResult(ruleNumber,
                                new RuleOutputClauseContainer(clause.getOutputClause(), empty), hitPolicy, executionContext);
                    } else {
                        super.composeOutputEntryResult(ruleNumber, clause, hitPolicy, executionContext);
                    }
                    return null;
                });
            }
        }.execute(decision, context);
    }

    @Override public Map<String, AbstractHitPolicy> getHitPolicyBehaviors() { return configuration.getHitPolicyBehaviors(); }
    @Override public void setHitPolicyBehaviors(Map<String, AbstractHitPolicy> behaviors) { configuration.setHitPolicyBehaviors(behaviors); }
    @Override public ExpressionManager getExpressionManager() { return configuration.getExpressionManager(); }
    @Override public void setExpressionManager(ExpressionManager manager) { configuration.setExpressionManager(manager); }
    @Override public ObjectMapper getObjectMapper() { return configuration.getObjectMapper(); }
    @Override public void setObjectMapper(ObjectMapper mapper) { configuration.setObjectMapper(mapper); }
}
