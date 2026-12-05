package dev.tylerbravin.wordle;

import dev.tylerbravin.wordle.config.GameProperties;
import dev.tylerbravin.wordle.ratelimit.RateLimitProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({GameProperties.class, RateLimitProperties.class})
public class WordleApplication {

    public static void main(String[] args) {
        SpringApplication.run(WordleApplication.class, args);
    }
}
