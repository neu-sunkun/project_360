package com.uobkh.caseapi.casehandling;

import com.uobkh.caseapi.common.GlobalExceptionHandler;
import com.uobkh.caseapi.workflow.CaseRecoveryAuthorization;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CaseControllerSearchTest {
    @Test
    void bindsIsoDatesAlongsideTextAndPaging() throws Exception {
        var service = mock(CaseService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new CaseController(service, mock(CaseRecoveryAuthorization.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/api/v1/cases/page").param("page", "2").param("size", "50")
                .param("search", "Customer").param("createdFrom", "2026-10-11").param("createdTo", "2026-10-12"))
                .andExpect(status().isOk());
        verify(service).list(2, 50, "Customer", LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 12));
    }

    @Test
    void retainsDefaultsWhenDatesAreOmitted() throws Exception {
        var service = mock(CaseService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new CaseController(service, mock(CaseRecoveryAuthorization.class))).build();
        mvc.perform(get("/api/v1/cases/page")).andExpect(status().isOk());
        verify(service).list(0, 25, "", null, null);
    }

    @Test
    void rejectsMalformedAndImpossibleDatesAsBadRequests() throws Exception {
        var service = mock(CaseService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new CaseController(service, mock(CaseRecoveryAuthorization.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        for (String date : new String[] { "11/10/2026", "2026-02-30", "not-a-date" }) {
            mvc.perform(get("/api/v1/cases/page").param("createdFrom", date)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }
}
