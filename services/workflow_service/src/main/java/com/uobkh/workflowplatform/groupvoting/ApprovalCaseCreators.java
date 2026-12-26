package com.uobkh.workflowplatform.groupvoting;

import com.uobkh.workflowplatform.delegation.DelegationEntraTokens;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ApprovalCaseCreators {
    private static final Logger log = LoggerFactory.getLogger(ApprovalCaseCreators.class);
    private static final Pattern LOCAL_ACTOR = Pattern.compile("local-[A-Za-z0-9@._-]{1,114}");
    private final CaseCreatorClient cases;
    private final TrustedCaseCreators trustedServices;

    public ApprovalCaseCreators(CaseCreatorClient cases, TrustedCaseCreators trustedServices) {
        this.cases = cases;
        this.trustedServices = trustedServices;
    }

    public String require(String reference, String caseNumber) {
        if (caseNumber == null || caseNumber.isBlank())
            throw new IllegalArgumentException("A case with a verified creator is required");
        String creator = cases.creator(reference, caseNumber);
        if (DelegationEntraTokens.isActor(creator) || isLocal(creator)) return creator;
        if (creator != null && creator.startsWith("service:") && trustedServices.contains(creator)) {
            log.debug("Case creator {} matched the trusted service creator list for case reference {}, case number {}",
                    creator, reference, caseNumber);
            return creator;
        }
        throw new CaseCreatorClient.UntrustedCreator();
    }

    static boolean isLocal(String creator) {
        return creator != null && LOCAL_ACTOR.matcher(creator).matches();
    }
}
