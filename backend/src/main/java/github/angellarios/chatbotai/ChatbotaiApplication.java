package github.angellarios.chatbotai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ChatbotaiApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChatbotaiApplication.class, args);
    }

}

