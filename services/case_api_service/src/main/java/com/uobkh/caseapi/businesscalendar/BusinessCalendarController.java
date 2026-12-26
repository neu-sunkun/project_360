package com.uobkh.caseapi.businesscalendar;

import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.BusinessCalendarResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.BusinessCalendarSummary;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.BusinessDateCalculationResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalculateBusinessDateRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalendarAuditPageResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CalendarVersionResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.ConfirmImportRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateCalendarRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateDraftRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.CreateExceptionRequest;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.ImportPreviewResponse;
import com.uobkh.caseapi.businesscalendar.BusinessCalendarDtos.UpdateDraftRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/v1/business-calendars")
@Validated
public class BusinessCalendarController {
    private final BusinessCalendarService service;

    public BusinessCalendarController(BusinessCalendarService service) {
        this.service = service;
    }

    @GetMapping
    public List<BusinessCalendarSummary> list() { return service.list(); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BusinessCalendarResponse create(@Valid @RequestBody CreateCalendarRequest request,
                                            @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) {
        return service.create(request, actor);
    }

    @GetMapping("/{id}")
    public BusinessCalendarResponse get(@PathVariable long id) { return service.get(id); }

    @GetMapping("/{id}/versions/{version}")
    public CalendarVersionResponse version(@PathVariable long id, @PathVariable int version) {
        return service.getVersion(id, version);
    }

    @PostMapping("/{id}/drafts")
    @ResponseStatus(HttpStatus.CREATED)
    public CalendarVersionResponse createDraft(@PathVariable long id,
                                               @Valid @RequestBody CreateDraftRequest request,
                                               @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) {
        return service.createDraft(id, request, actor);
    }

    @PutMapping("/{id}/draft")
    public CalendarVersionResponse updateDraft(@PathVariable long id,
                                               @Valid @RequestBody UpdateDraftRequest request,
                                               @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) {
        return service.updateDraft(id, request, actor);
    }

    @PostMapping("/{id}/draft/exceptions")
    @ResponseStatus(HttpStatus.CREATED)
    public CalendarVersionResponse addException(@PathVariable long id,
                                                @Valid @RequestBody CreateExceptionRequest request,
                                                @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) {
        return service.addException(id, request, actor);
    }

    @DeleteMapping("/{id}/draft/exceptions/{exceptionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteException(@PathVariable long id, @PathVariable long exceptionId,
                                @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) {
        service.deleteException(id, exceptionId, actor);
    }

    @PostMapping(path = "/{id}/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportPreviewResponse previewImport(
            @PathVariable long id,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) @Size(max = 200) String sourceName,
            @RequestParam(required = false) @Size(max = 1000) String sourceUrl,
            @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) throws IOException {
        return service.previewImport(id, file, sourceName, sourceUrl, actor);
    }

    @PostMapping("/{id}/imports/{importId}/confirm")
    public ImportPreviewResponse confirmImport(@PathVariable long id, @PathVariable long importId,
                                               @Valid @RequestBody ConfirmImportRequest request,
                                               @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) {
        return service.confirmImport(id, importId, request.replaceConflicts(), actor);
    }

    @PostMapping("/{id}/draft/publish")
    public CalendarVersionResponse publish(@PathVariable long id,
                                           @RequestHeader(value = "X-Actor", defaultValue = "local-admin") String actor) {
        return service.publish(id, actor);
    }

    @GetMapping("/{id}/audit")
    public CalendarAuditPageResponse audit(@PathVariable long id,
                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                           @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return service.audit(id, page, size);
    }

    @PostMapping("/{id}/calculate")
    public BusinessDateCalculationResponse calculate(@PathVariable long id,
                                                     @Valid @RequestBody CalculateBusinessDateRequest request) {
        return service.calculate(id, request);
    }
}
