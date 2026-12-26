package com.workbench.tools;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;

/** Operator command only. Refuses overwrite and never prints private material. */
public final class GenerateServiceSigningKey {
  private GenerateServiceSigningKey(){}
  public static void main(String[] args)throws Exception {
    if(args.length!=1)throw new IllegalArgumentException("Provide a new protected output file path");
    Path path=Path.of(args[0]);
    var key=new ECKeyGenerator(Curve.P_256).keyID("service-"+UUID.randomUUID()).generate();
    if(Files.getFileStore(path.toAbsolutePath().getParent()).supportsFileAttributeView("posix"))
      Files.createFile(path,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    else Files.createFile(path);
    Files.writeString(path,key.toJSONString(),StandardOpenOption.WRITE);
    System.out.println("Service signing key saved; restrict access and provision through the approved Secret process.");
  }
}
