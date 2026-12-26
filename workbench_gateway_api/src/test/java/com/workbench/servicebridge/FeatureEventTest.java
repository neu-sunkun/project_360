package com.workbench.servicebridge;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.workbench.notification.*;
import com.workbench.shared.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
class FeatureEventTest {
  @Test void callbacksReuseTheExistingNotificationPipelineAndRequireServiceTrust() {
    var channel=mock(ServiceChannel.class);var notifications=mock(Notifications.class);
    var controller=new FeatureEventController(channel,notifications);var request=new MockHttpServletRequest();
    var job=Json.map("id","fixture-job","report_key","master-search","owner_key","entra:fixture-owner","row_count",10);
    controller.exported(job,request);verify(channel).verify(request);verify(notifications).receiveClient(ClientNotificationMessages.export(job));
    var event=Json.map("source","inhouse-systems","eventType","pdpa-consent-created");
    controller.pdpa(event,request);verify(notifications).receiveClient(event);
    reset(channel,notifications);doThrow(new ApiException(401,"Private service authentication required")).when(channel).verify(request);
    assertEquals(401,assertThrows(ApiException.class,()->controller.exported(job,request)).status);
    assertEquals(401,assertThrows(ApiException.class,()->controller.pdpa(event,request)).status);
    verifyNoInteractions(notifications);
    reset(channel);
    assertEquals(400,assertThrows(ApiException.class,()->controller.pdpa(job,request)).status);
    verifyNoInteractions(notifications);
  }
}
