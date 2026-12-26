package com.workbench.servicebridge;
import com.workbench.shared.Env;import java.util.*;import org.springframework.stereotype.Component;
@Component public class ExportNotifications {final FeatureHttp http;final Env env;
public ExportNotifications(FeatureHttp http,Env env){this.http=http;this.env=env;}
public void exported(Map<String,Object> job){http.call(env.get("WORKBENCH_GATEWAY_URL","http://backend:4000")+"/internal/features/export-notification",job,null);}}
