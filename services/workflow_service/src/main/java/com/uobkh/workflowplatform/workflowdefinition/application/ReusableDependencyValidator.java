package com.uobkh.workflowplatform.workflowdefinition.application;

import com.uobkh.workflowplatform.workflowdefinition.infrastructure.WorkflowDependencyRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class ReusableDependencyValidator {

    private final WorkflowDependencyRepository dependencyRepository;

    public ReusableDependencyValidator(WorkflowDependencyRepository dependencyRepository) {
        this.dependencyRepository = dependencyRepository;
    }

    public void validate(UUID parentId, List<ReusableReference> proposedReferences) {
        Map<UUID, Set<UUID>> graph = new HashMap<>();
        dependencyRepository.findAll().forEach(dependency -> graph
                .computeIfAbsent(dependency.getParentWorkflowDefinitionId(), ignored -> new HashSet<>())
                .add(dependency.getChildWorkflowDefinitionId()));
        graph.put(parentId, proposedReferences.stream()
                .map(ReusableReference::childWorkflowDefinitionId)
                .collect(java.util.stream.Collectors.toSet()));

        for (ReusableReference reference : proposedReferences) {
            List<UUID> path = path(reference.childWorkflowDefinitionId(), parentId, graph);
            if (!path.isEmpty()) {
                List<UUID> cycle = new ArrayList<>();
                cycle.add(parentId);
                cycle.addAll(path);
                throw WorkflowExceptions.cycle("Circular reusable workflow dependency detected: " +
                        cycle.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(" -> ")));
            }
        }
    }

    private List<UUID> path(UUID start, UUID goal, Map<UUID, Set<UUID>> graph) {
        record Step(UUID node, List<UUID> path) { }
        ArrayDeque<Step> queue = new ArrayDeque<>();
        Set<UUID> visited = new HashSet<>();
        queue.add(new Step(start, List.of(start)));
        while (!queue.isEmpty()) {
            Step step = queue.removeFirst();
            if (!visited.add(step.node())) {
                continue;
            }
            if (step.node().equals(goal)) {
                return step.path();
            }
            for (UUID next : graph.getOrDefault(step.node(), Set.of())) {
                List<UUID> nextPath = new ArrayList<>(step.path());
                nextPath.add(next);
                queue.addLast(new Step(next, nextPath));
            }
        }
        return List.of();
    }
}

