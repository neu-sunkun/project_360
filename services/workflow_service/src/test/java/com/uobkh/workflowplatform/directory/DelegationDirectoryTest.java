package com.uobkh.workflowplatform.directory;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.workflowplatform.common.api.ApiException;
import org.junit.jupiter.api.*;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class DelegationDirectoryTest {
    static final String TENANT="11111111-1111-1111-1111-111111111111",OWNER="22222222-2222-2222-2222-222222222222",NOMINEE="33333333-3333-3333-3333-333333333333",GROUP="44444444-4444-4444-4444-444444444444";
    HttpServer server;EntraUserDirectory directory;String base,query,next;String country="Singapore",department="Fixture O'Neil Finance";boolean readable=true;
    @BeforeEach void setup()throws Exception{
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);base="http://127.0.0.1:"+server.getAddress().getPort()+"/v1.0";
        server.createContext("/token",x->EntraUserDirectoryTest.respond(x,200,"{\"access_token\":\"fixture\",\"expires_in\":3600}"));
        server.createContext("/v1.0/",x->{
            assertThat(x.getRequestHeaders().getFirst("ConsistencyLevel")).isEqualTo("eventual");
            query=x.getRequestURI().getRawQuery();String path=x.getRequestURI().getPath();String body;
            if(path.contains("transitiveMemberOf"))body="{\"value\":[{\"id\":\""+GROUP+"\",\"displayName\":"+(readable?"\"Fixture group\"":"null")+"}]}";
            else if(path.contains("transitiveMembers"))body="{\"value\":["+person(NOMINEE)+","+person(OWNER)+"]"+(next==null?"":",\"@odata.nextLink\":\""+next+"\"")+"}";
            else body=person(OWNER);
            EntraUserDirectoryTest.respond(x,200,body);
        });server.start();
        directory=new EntraUserDirectory(TENANT,OWNER,"fixture_secret",HttpClient.newHttpClient(),URI.create(base.replace("/v1.0","/token")),base);
    }
    String person(String id){return "{\"id\":\""+id+"\",\"displayName\":\"Fixture user\",\"accountEnabled\":true,\"userType\":\"Member\",\"country\":\""+country+"\",\"department\":\""+department+"\"}";}
    String identity(String oid){return "entra-"+TENANT+"-"+oid;}
    @AfterEach void cleanup(){server.stop(0);}
    @Test void retrievesPolicyFieldsAndRequiresReadableSharedGroupNames(){
        assertThat(directory.profile(identity(OWNER))).extracting(DirectoryProfile::country,DirectoryProfile::department).containsExactly("Singapore",department);
        assertThat(directory.groups(identity(OWNER))).containsExactly(new DirectoryGroup(GROUP,"Fixture group"));
        readable=false;assertThatThrownBy(()->directory.groups(identity(OWNER))).isInstanceOf(ApiException.class).hasMessageContaining("readable");
        assertThatThrownBy(()->directory.profile("entra-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa-"+OWNER)).isInstanceOf(ApiException.class);
    }
    @Test void bindsCandidatePaginationToExactGroupDepartmentAndSearchAndRejectsForeignHost(){
        var owner=directory.profile(identity(OWNER));
        assertThat(directory.candidates(owner,GROUP,"Fixture",null).items()).extracting(DirectoryProfile::id).containsExactly(identity(NOMINEE));
        assertThat(URLDecoder.decode(query,StandardCharsets.UTF_8)).contains("country eq 'Singapore'","department eq 'Fixture O''Neil Finance'","userType eq 'Member'","$orderby=displayName");
        next=base+"/groups/"+GROUP+"/transitiveMembers/microsoft.graph.user?"+query+"&%24skiptoken=fixture";
        var page=directory.candidates(owner,GROUP,"Fixture",null);directory.candidates(owner,GROUP,"Fixture",page.nextCursor());
        assertThatThrownBy(()->directory.candidates(owner,GROUP,"Other",page.nextCursor())).isInstanceOf(ApiException.class);
        String foreign=Base64.getUrlEncoder().withoutPadding().encodeToString("https://evil.example/users?$skiptoken=fixture".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(()->directory.candidates(owner,GROUP,"Fixture",foreign)).isInstanceOf(ApiException.class);
        next=null;country="Malaysia";assertThat(directory.candidates(owner,GROUP,"",null).items()).isEmpty();
        country="Singapore";department="Other department";assertThat(directory.candidates(owner,GROUP,"",null).items()).isEmpty();
    }
}
