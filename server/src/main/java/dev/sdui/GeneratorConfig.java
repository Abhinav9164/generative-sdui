package dev.sdui;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class GeneratorConfig {
    @Bean
    UiGenerator uiGenerator(JsonMapper mapper,
                            @Value("${sdui.mock}") boolean mock,
                            @Value("${sdui.demo}") boolean demo,
                            @Value("${sdui.model}") String model,
                            @Value("${sdui.mock-delay-ms}") long delayMs,
                            @Value("${ANTHROPIC_API_KEY:}") String apiKey) {
        // A public demo never calls Claude, even if a key is set by mistake.
        boolean useMock = mock || demo || apiKey.isBlank();
        LoggerFactory.getLogger(getClass()).info("Generator: {}", useMock ? "mock" : model);
        return useMock
                ? new MockGenerator(mapper, delayMs)
                : new ClaudeGenerator(AnthropicOkHttpClient.builder().apiKey(apiKey).build(), model, mapper);
    }
}
