package com.workbench.entra;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;

class TokenRenewalFailureTest {
  static OAuth2AuthorizationException refused(String code) {
    return new OAuth2AuthorizationException(new OAuth2Error(code,"AADSTS0000: synthetic description\r\nTrace ID: 0",null));
  }

  @Test void entraRefusingTheRefreshAsksForSignInWhateverItsCode() {
    for(String code:new String[]{"invalid_grant","interaction_required","invalid_client","invalid_scope","invalid_request","unauthorized_client"}) {
      var failure=IdentityController.renewalFailure("workbench",refused(code));
      assertEquals(401,failure.status,code);assertEquals("SIGN_IN_REQUIRED",failure.code);
    }
  }

  @Test void aTransportFailureOrUnreadableReplyIsTemporary() {
    var transport=IdentityController.renewalFailure("workbench",refused("invalid_token_response"));
    assertEquals(503,transport.status);assertEquals("TOKEN_RENEWAL_UNAVAILABLE",transport.code);
    var other=IdentityController.renewalFailure("workbench",new IllegalStateException("Redis unavailable"));
    assertEquals(503,other.status);
  }

  @Test void loggedTextStaysOnOneBoundedLine() {
    assertEquals("AADSTS0000: synthetic Trace ID: 0",IdentityController.loggable("AADSTS0000: synthetic\r\n\tTrace ID: 0"));
    assertEquals("-",IdentityController.loggable(null));
    assertEquals(501,IdentityController.loggable("x".repeat(900)).length());
  }
}
