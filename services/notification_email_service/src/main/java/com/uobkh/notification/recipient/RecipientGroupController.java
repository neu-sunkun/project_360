package com.uobkh.notification.recipient;

import com.uobkh.notification.common.Keys;
import com.uobkh.notification.recipient.RecipientDtos.RecipientGroupResponse;
import com.uobkh.notification.recipient.RecipientDtos.ReplaceRecipientGroupRequest;
import com.uobkh.notification.template.authoring.TemplateAuthoringAccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/recipient-groups")
public class RecipientGroupController {
    private final RecipientGroupService service;
    private final TemplateAuthoringAccess authoring;

    public RecipientGroupController(RecipientGroupService service, TemplateAuthoringAccess authoring) {
        this.service = service;
        this.authoring = authoring;
    }

    @GetMapping
    public List<RecipientGroupResponse> list() { return service.list(); }

    @GetMapping("/{key}")
    public RecipientGroupResponse get(@PathVariable @Pattern(regexp = Keys.PATTERN) String key) {
        return service.get(key);
    }

    @PutMapping("/{key}")
    public RecipientGroupResponse replace(@PathVariable @Pattern(regexp = Keys.PATTERN) String key,
                                          @Valid @RequestBody ReplaceRecipientGroupRequest request,
                                          HttpServletRequest servletRequest) {
        var actor = authoring.current(servletRequest);
        actor.requireEditor();
        return service.replace(key, request, actor.actor());
    }
}
