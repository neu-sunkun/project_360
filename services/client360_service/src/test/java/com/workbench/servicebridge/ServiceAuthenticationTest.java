package com.workbench.servicebridge;
import static org.junit.jupiter.api.Assertions.*;
import com.workbench.security.User;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.*;
class ServiceAuthenticationTest {
 @TempDir Path temp;
 @Test void apiNeedsGatewaySignatureAndActorWhileHealthRemainsPublic() throws Exception {
  var fixture=new FeatureTestCredentials(temp);var filter=new ServiceAuthentication(fixture.channel("client360"));var passed=new AtomicInteger();
  var missing=new MockHttpServletRequest("GET","/api/client-information/clients");var response=new MockHttpServletResponse();
  filter.doFilter(missing,response,(r,s)->passed.incrementAndGet());assertEquals(401,response.getStatus());assertEquals(0,passed.get());
  var noActor=fixture.request("gateway","client360","GET","/api/client-information/clients",null);response=new MockHttpServletResponse();
  filter.doFilter(noActor,response,(r,s)->passed.incrementAndGet());assertEquals(401,response.getStatus());assertEquals(0,passed.get());
  var valid=fixture.request("gateway","client360","GET","/api/client-information/clients",ServiceChannelTest.user());
  filter.doFilter(valid,new MockHttpServletResponse(),(r,s)->passed.incrementAndGet());assertEquals(1,passed.get());assertEquals("fixture-user",((User)valid.getAttribute("user")).oid());
  filter.doFilter(new MockHttpServletRequest("GET","/health"),new MockHttpServletResponse(),(r,s)->passed.incrementAndGet());assertEquals(2,passed.get());
 }
}
