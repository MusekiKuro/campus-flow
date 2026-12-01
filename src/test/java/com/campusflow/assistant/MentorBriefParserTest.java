package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.campusflow.shared.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class MentorBriefParserTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final InceptionAssistantGateway gateway = new InceptionAssistantGateway(new AssistantProperties(), mapper);
    private static final String QUESTION = "{\"question\":\"Q?\",\"sourceIds\":[\"project:12\"]}";

    private byte[] envelope(String briefJson) {
        String content = mapper.writeValueAsString(briefJson);
        return ("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":" + content + "}}]}").getBytes(StandardCharsets.UTF_8);
    }

    private String brief(List<String> questions) {
        return (
            "{\"summary\":\"S\",\"risksAndReturns\":\"R\",\"teamBalance\":\"B\",\"suggestedQuestions\":[" +
            String.join(",", questions) +
            "]}"
        );
    }

    @Test
    void parsesThreeToFiveQuestionsWithSourceIds() {
        AssistantGateway.BriefResult result = gateway.parseBrief(envelope(brief(Collections.nCopies(3, QUESTION))));
        assertEquals("S", result.summary());
        assertEquals(3, result.questions().size());
        assertEquals(List.of("project:12"), result.questions().get(0).sourceIds());
        assertEquals(
            5,
            gateway
                .parseBrief(envelope(brief(Collections.nCopies(5, QUESTION))))
                .questions()
                .size()
        );
    }

    @Test
    void rejectsWrongQuestionCountExtraFieldsAndBlankText() {
        assertThrows(ApiException.class, () -> gateway.parseBrief(envelope(brief(Collections.nCopies(2, QUESTION)))));
        assertThrows(ApiException.class, () -> gateway.parseBrief(envelope(brief(Collections.nCopies(6, QUESTION)))));
        assertThrows(ApiException.class, () -> gateway.parseBrief(envelope(brief(List.of(QUESTION, QUESTION, "{\"question\":\"Q\"}")))));
        assertThrows(ApiException.class, () ->
            gateway.parseBrief(
                envelope(
                    "{\"summary\":\" \",\"risksAndReturns\":\"R\",\"teamBalance\":\"B\",\"suggestedQuestions\":[" +
                        String.join(",", Collections.nCopies(3, QUESTION)) +
                        "]}"
                )
            )
        );
        assertThrows(ApiException.class, () ->
            gateway.parseBrief(
                envelope(
                    "{\"summary\":\"S\",\"risksAndReturns\":\"R\",\"teamBalance\":\"B\",\"extra\":1,\"suggestedQuestions\":[" +
                        String.join(",", Collections.nCopies(3, QUESTION)) +
                        "]}"
                )
            )
        );
    }
}
