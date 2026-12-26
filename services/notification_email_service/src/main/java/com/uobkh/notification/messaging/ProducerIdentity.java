package com.uobkh.notification.messaging;

import com.uobkh.notification.config.NotificationProperties;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Who published a message, as proven by the broker. RabbitMQ rejects a message whose {@code user_id} property
 * differs from the publishing connection's user, so a {@code user_id} that arrives cannot be forged.
 *
 * <p>Previously queued replay messages may carry their original publisher in
 * {@link #ORIGINAL_USER_HEADER}. That header is trusted only on messages this service published itself, so a
 * producer cannot use it to pose as another.
 */
@Component
public class ProducerIdentity {
    public static final String ORIGINAL_USER_HEADER = "x-original-user-id";

    private final String selfUser;
    private final Map<String, String> producers;

    public ProducerIdentity(@Value("${spring.rabbitmq.username}") String selfUser, NotificationProperties properties) {
        this.selfUser = selfUser;
        this.producers = properties.messaging().producers();
    }

    /** The RabbitMQ user that first published the message, or null when it carried no {@code user_id}. */
    public String originalUser(MessageProperties properties) {
        String user = properties.getReceivedUserId();
        if (selfUser.equals(user) && properties.getHeader(ORIGINAL_USER_HEADER) instanceof Object original) {
            return original.toString();
        }
        return user;
    }

    /** The registered producer key for a RabbitMQ user, or null when the user is not a registered producer. */
    public String producerKey(String user) {
        return user == null ? null : producers.get(user);
    }
}
