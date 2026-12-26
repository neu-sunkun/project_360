package com.uobkh.pif.extraction;

import com.uobkh.pif.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * The prompt and output contract the Bedrock and batch tests start from: the text a reviewer last saved from either
 * page, else the built-in one. Saving is optimistic: a save names the version its editor started from, and a newer
 * save in between is a conflict, so nobody overwrites a change they have not seen. The contract is instructions only:
 * the reply is still held to {@link ModelFields} in code, whatever it says.
 */
@Component
public class Instructions {
    public enum Kind {
        PROMPT, CONTRACT;

        public static Kind of(String path) {
            for (Kind kind : values()) if (kind.name().toLowerCase(Locale.ROOT).equals(path)) return kind;
            throw new ApiException(HttpStatus.NOT_FOUND, "INSTRUCTION_NOT_FOUND", "Only the prompt and the contract are saved");
        }
    }

    /** One saved version. */
    public record Saved(UUID id, String value, String savedBy, Instant savedAt) { }

    /** What a page shows: the text and, when saved, its version and who saved it; version null is the built-in text. */
    public record Text(String value, UUID version, String savedBy, Instant savedAt, boolean builtIn) {
        public static Text of(Saved saved) {
            return new Text(saved.value(), saved.id(), saved.savedBy(), saved.savedAt(), false);
        }
    }

    public record View(Text prompt, Text contract, String builtInPrompt, String builtInContract, int maxLength) { }

    public interface Store {
        Optional<Saved> latest(Kind kind);

        /** Empty when basedOn is no longer the newest version. */
        Optional<Saved> save(Kind kind, UUID basedOn, Saved version);
    }

    private final Store store;
    private final Clock clock;
    private final String builtInContract;

    @Autowired
    public Instructions(Store store, JsonMapper json, Clock clock) {
        this(store, clock, new ModelExtractor(json).builtInContract());
    }

    public Instructions(Store store, Clock clock, String builtInContract) {
        this.store = store;
        this.clock = clock;
        this.builtInContract = builtInContract;
    }

    public Text prompt() {
        return current(Kind.PROMPT);
    }

    public Text contract() {
        return current(Kind.CONTRACT);
    }

    public View view() {
        return new View(prompt(), contract(), ModelExtractor.DEFAULT_PROMPT, builtInContract, ModelExtractor.MAX_PROMPT);
    }

    public Text save(Kind kind, String value, UUID basedOn, String actor) {
        String name = kind == Kind.PROMPT ? "prompt" : "contract";
        if (value == null || value.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, kind.name() + "_REQUIRED", "The " + name + " is empty");
        }
        if (value.length() > ModelExtractor.MAX_PROMPT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, kind.name() + "_TOO_LONG",
                    "The " + name + " is over " + ModelExtractor.MAX_PROMPT + " characters");
        }
        Saved version = new Saved(UUID.randomUUID(), value, actor, clock.instant());
        return Text.of(store.save(kind, basedOn, version).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT,
                "INSTRUCTION_CHANGED", "Someone saved a newer " + name + " since you loaded it. Reload the page to "
                        + "see it, then edit and save again.")));
    }

    private Text current(Kind kind) {
        return store.latest(kind).map(Text::of).orElseGet(() -> new Text(
                kind == Kind.PROMPT ? ModelExtractor.DEFAULT_PROMPT : builtInContract, null, null, null, true));
    }
}
