package com.uobkh.workflowplatform.workflowdefinition.application;

import java.util.List;

public record PreparedBpmn(String executableXml, List<ReusableReference> reusableReferences) {
}

