package com.medhead.recommendation.adapters.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.LocalHospitalView;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class StateRecordHandlerTest {

    private static final UUID ID = UUID.randomUUID();
    private final LocalHospitalView view = new LocalHospitalView();
    private final StateRecordHandler handler = new StateRecordHandler(new UpdateLocalView(view), JsonMapper.builder().build());

    private static ConsumerRecord<String, String> record(String topic, String key, String value, String ceType) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(topic, 0, 0, key, value);
        if (ceType != null) {
            record.headers().add("ce_type", ceType.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }

    private static String profile(UUID id, long version) {
        return """
                {"hospitalId":"%s","version":%d,"name":"Hôpital A","latitude":51.5123,"longitude":-0.1234,
                 "specialties":["cardiology"]}""".formatted(id, version);
    }

    private static String capacity(UUID id, long version, int beds) {
        return """
                {"hospitalId":"%s","version":%d,"availableBeds":%d}""".formatted(id, version, beds);
    }

    @Test
    void appliesProfileAndCapacity() {
        assertThat(handler.handle(record(StateTopics.PROFILE, ID.toString(), profile(ID, 1), StateTopics.PROFILE))).isTrue();
        assertThat(handler.handle(record(StateTopics.CAPACITY, ID.toString(), capacity(ID, 1, 2), StateTopics.CAPACITY))).isTrue();

        assertThat(view.candidates()).singleElement().extracting(CandidateHospital::availableBeds).isEqualTo(2);
    }

    @Test
    void tombstoneRemovesTheHospital() {
        handler.handle(record(StateTopics.PROFILE, ID.toString(), profile(ID, 1), StateTopics.PROFILE));
        handler.handle(record(StateTopics.CAPACITY, ID.toString(), capacity(ID, 1, 2), StateTopics.CAPACITY));

        assertThat(handler.handle(record(StateTopics.CAPACITY, ID.toString(), null, StateTopics.CAPACITY))).isTrue();

        assertThat(view.candidates()).isEmpty();
    }

    @Test
    void unreadableRecordsAreSkippedWithoutLoggingTheirContent(CapturedOutput output) {
        String p = StateTopics.PROFILE;
        String c = StateTopics.CAPACITY;
        assertThat(handler.handle(record(p, ID.toString(), "{not json", p))).isFalse();
        assertThat(handler.handle(record(p, ID.toString(), profile(ID, 1), c))).isFalse();
        assertThat(handler.handle(record(p, ID.toString(), profile(ID, 1), null))).isFalse();
        assertThat(handler.handle(record(p, UUID.randomUUID().toString(), profile(ID, 1), p))).isFalse();
        assertThat(handler.handle(record(p, "not-a-uuid", profile(ID, 1), p))).isFalse();
        assertThat(handler.handle(record(c, ID.toString(), "{\"hospitalId\":\"" + ID + "\"}", c))).isFalse();
        assertThat(handler.handle(record(c, ID.toString(), capacity(ID, 1, -1), c))).isFalse();

        assertThat(view.candidates()).isEmpty();
        assertThat(output).contains("Ignoring unreadable record").doesNotContain("51.5123").doesNotContain("-0.1234");
    }
}
