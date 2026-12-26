package com.uobkh.pif.extraction;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** The saved instructions in memory, with the repository's rule: a save must name the newest version. */
public class MemoryInstructionStore implements Instructions.Store {
    private final Map<Instructions.Kind, List<Instructions.Saved>> versions = new EnumMap<>(Instructions.Kind.class);

    @Override
    public synchronized Optional<Instructions.Saved> latest(Instructions.Kind kind) {
        List<Instructions.Saved> saved = versions.getOrDefault(kind, List.of());
        return saved.isEmpty() ? Optional.empty() : Optional.of(saved.getLast());
    }

    @Override
    public synchronized Optional<Instructions.Saved> save(Instructions.Kind kind, UUID basedOn, Instructions.Saved version) {
        if (!Objects.equals(latest(kind).map(Instructions.Saved::id).orElse(null), basedOn)) return Optional.empty();
        versions.computeIfAbsent(kind, key -> new ArrayList<>()).add(version);
        return Optional.of(version);
    }
}
