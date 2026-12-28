package com.spendid.assistant;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class GroqTests {
	private final ObjectMapper mapper = new ObjectMapper();

	private ModelClient client(String key) {
		return new ModelClient(mapper, ModelClient.Provider.GROQ, "local",
				URI.create("https://example.com"), "other", "unused-openai-key", key);
	}

	@Test
	void onlyUsesDedicatedKeyAndApprovedData() {
		assertThat(client("").enabled()).isFalse();
		var groq = client("test-only");
		assertThat(groq.enabled()).isTrue();
		assertThat(groq.destination()).isEqualTo("api.groq.com");
		var input = "{\"description\":\"Milk\",\"categories\":[\"Groceries\"]}";
		JsonNode body = mapper.valueToTree(Groq.request(groq.name(), "Choose", input, 1));
		assertThat(body.at("/messages/1/content").asString()).isEqualTo(input);
		assertThat(body.at("/response_format/json_schema/schema/properties/choice/enum").toString()).isEqualTo("[0,1]");
	}

	@Test
	void rejectsUnexpectedAndInvalidChoices() {
		var groq = client("test-only");
		assertThat(groq.selection(reply("{\"choice\":1}"), 1)).isEqualTo(1);
		for (String invalid : List.of("{\"choice\":2}", "{\"choice\":-1}", "{\"choice\":1,\"extra\":1}")) {
			assertThatThrownBy(() -> groq.selection(reply(invalid), 1)).isInstanceOf(ResponseStatusException.class);
		}
	}

	private JsonNode reply(String content) {
		return mapper.valueToTree(Map.of("choices", List.of(Map.of("finish_reason", "stop",
				"message", Map.of("content", content)))));
	}
}
