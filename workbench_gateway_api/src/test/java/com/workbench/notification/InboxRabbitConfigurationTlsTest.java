package com.workbench.notification;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import com.workbench.shared.Env;
import org.springframework.mock.env.MockEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InboxRabbitConfigurationTlsTest {
  @TempDir Path temp;

  @Test
  void refusesSelfSignedBrokerCertificate() throws Exception {
    var keyStore = temp.resolve("broker.p12");
    String password = "test-fixture";
    var keytool = Path.of(System.getProperty("java.home"), "bin",
        System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool");
    var generate = new ProcessBuilder(keytool.toString(), "-genkeypair", "-keyalg", "RSA",
        "-dname", "CN=localhost", "-ext", "SAN=IP:127.0.0.1", "-alias", "broker",
        "-validity", "1", "-storetype", "PKCS12", "-keystore", keyStore.toString(),
        "-storepass", password, "-noprompt")
        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    try {
      assertTrue(generate.waitFor(30, TimeUnit.SECONDS), "keytool did not complete");
      assertEquals(0, generate.exitValue(), "keytool failed to generate the broker fixture");
    } finally {
      if (generate.isAlive()) generate.destroyForcibly();
    }

    var keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    keys.init(KeyStore.getInstance(keyStore.toFile(), password.toCharArray()), password.toCharArray());
    var serverContext = SSLContext.getInstance("TLS");
    serverContext.init(keys.getKeyManagers(), null, null);
    var passwordFile = Files.writeString(temp.resolve("broker-password"), password);
    try (var workers = Executors.newSingleThreadExecutor();
         var server = (SSLServerSocket) serverContext.getServerSocketFactory()
             .createServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      server.setSoTimeout(5000);
      var handshake = workers.submit(() -> {
        try (var peer = (SSLSocket) server.accept()) {
          peer.setSoTimeout(5000);
          peer.startHandshake();
        } catch (IOException ignored) {
          // The client may close the socket before the server receives its TLS alert.
        }
      });

      var env = new MockEnvironment()
          .withProperty("INBOX_RABBITMQ_USERNAME", "inbox-test")
          .withProperty("INBOX_RABBITMQ_PASSWORD_FILE", passwordFile.toString())
          .withProperty("INBOX_RABBITMQ_HOST", "127.0.0.1")
          .withProperty("INBOX_RABBITMQ_PORT", Integer.toString(server.getLocalPort()))
          .withProperty("INBOX_RABBITMQ_TLS", "true");
      var factory = new InboxRabbitConfiguration().inboxConnectionFactory(new Env(env));
      var rejected = assertThrows(SSLHandshakeException.class, () -> {
        try (var connection = factory.getRabbitConnectionFactory().newConnection()) {
          fail("The client accepted an untrusted broker certificate");
        }
      });
      assertInstanceOf(CertificateException.class, rejected.getCause());
      handshake.get(5, TimeUnit.SECONDS);
    }
  }
}
