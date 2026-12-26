package com.spendid.identity;

import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class SharedEventApiTests extends AuthenticatedApiTest {
	private static final String DINNER = """
			{"name":"Dinner","ownerName":"Alex","eventDate":"2025-01-02"}
			""";
	private static final String GUEST = """
			{"name":"Sam","contactReference":"Book club"}
			""";

	@Test
	void privateRosterIsRetrySafeAndCreatesNoCashMovement() throws Exception {
		var key = randomUUID();
		var id = create(alice,"events",key,DINNER);
		assertThat(create(alice,"events",key,DINNER)).isEqualTo(id);
		call(alice,"events","POST",key,DINNER.replace("Dinner","Lunch"),409);
		var path = "events/"+id;
		var roster = path+"/participants";
		call(bob,path,"GET",randomUUID(),"",404);
		call(bob,roster,"POST",key,GUEST,404);
		assertThat(get(bob,"events").size()).isZero();
		assertThat(create(bob,"events",key,DINNER)).isNotEqualTo(id);
		var participant = create(alice,roster,key,GUEST);
		assertThat(create(alice,roster,key,GUEST)).isEqualTo(participant);
		call(alice,roster,"POST",key,GUEST.replace("Sam","Jo"),409);
		var event = get(alice,path);
		assertThat(get(alice,"events").path(0)).isEqualTo(event);
		assertThat(event.path("participants").size()).isEqualTo(2);
		assertThat(event.at("/participants/0/type").asString()).isEqualTo("OWNER");
		assertThat(event.at("/participants/1/type").asString()).isEqualTo("EXTERNAL");
		assertThat(event.at("/participants/1/id").asString()).isEqualTo(participant);
		assertThat(event.at("/participants/1/contactReference").asString()).isEqualTo("Book club");
		assertThat(count("financial_transactions")).isZero();
		assertThat(count("journal_lines")).isZero();
		assertThat(count("ledger_accounts")).isZero();
	}

	@Test
	void concurrentAddsHaveStablePositionsAndOneReceiptPerRequest() throws Exception {
		var event = create(alice,"events",randomUUID(),DINNER);
		var path = "events/"+event+"/participants";
		var key = randomUUID();
		try (var pool = Executors.newFixedThreadPool(3)) {
			var one = pool.submit(() -> create(alice,path,key,GUEST));
			var retry = pool.submit(() -> create(alice,path,key,GUEST));
			var other = pool.submit(() -> create(alice,path,randomUUID(),GUEST));
			var id = one.get(15,TimeUnit.SECONDS);
			assertThat(retry.get(15,TimeUnit.SECONDS)).isEqualTo(id);
			assertThat(other.get(15,TimeUnit.SECONDS)).isNotEqualTo(id);
		}
		var participants = get(alice,"events/"+event).path("participants");
		assertThat(participants.size()).isEqualTo(3);
		for (int i = 0; i < 3; i++) {
			assertThat(participants.path(i).path("position").asInt()).isEqualTo(i);
		}
		assertThat(count("command_receipts")).isEqualTo(3);
	}

	@Test
	void invalidNamesAndCrossOwnerDatabaseLinksFail() throws Exception {
		call(alice,"events","POST",randomUUID(),DINNER.replace("Alex"," "),400);
		var id = create(alice,"events",randomUUID(),DINNER);
		call(alice,"events/"+id+"/participants","POST",randomUUID(),GUEST.replace("Sam"," "),400);
		assertThatThrownBy(() -> db.update("""
				insert into event_participants(id,user_id,event_id,name,participant_type,position)
				values (gen_random_uuid(),?,?,'Other','EXTERNAL',1)
				""", bob.id(), UUID.fromString(id))).isInstanceOf(DataIntegrityViolationException.class);
		assertThat(count("event_participants")).isEqualTo(1);
		assertThat(count("command_receipts")).isEqualTo(1);
	}

	private static final String PREVIEW = """
			{"method":"%s","currency":"INR","amount":"%s","shares":[%s]}
			""";

	private String share(String id) {
		return "{\"participantId\":\"" + id + "\"}";
	}

	private String share(String id, String value) {
		return "{\"participantId\":\"" + id + "\",\"value\":\"" + value + "\"}";
	}

	@Test
	void exactSplitsUseRosterOrderAndNeverPostOrReserveAKey() throws Exception {
		var event = "events/" + create(alice,"events",randomUUID(),DINNER);
		var owner = get(alice,event).at("/participants/0/id").asString();
		var sam = create(alice,event+"/participants",randomUUID(),GUEST);
		var jo = create(alice,event+"/participants",randomUUID(),GUEST.replace("Sam","Jo"));
		var path = event + "/split-preview";
		var key = randomUUID();
		var equal = PREVIEW.formatted("EQUAL","10",String.join(",",share(jo),share(sam),share(owner)));
		var result = call(alice,path,"POST",key,equal,200);
		assertThat(result.at("/allocations/0/participantId").asString()).isEqualTo(owner);
		assertThat(result.at("/allocations/0/amount").asString()).isEqualTo("3.34");
		assertThat(result.at("/allocations/1/amount").asString()).isEqualTo("3.33");
		assertThat(result.at("/allocations/2/amount").asString()).isEqualTo("3.33");
		var tiny = call(alice,path,"POST",key,equal.replace("\"10\"","\"0.02\""),200);
		assertThat(tiny.at("/allocations/1/amount").asString()).isEqualTo("0.01");
		assertThat(tiny.at("/allocations/2/amount").asString()).isEqualTo("0.00");
		var custom = PREVIEW.formatted("CUSTOM","999999999999999.99",
				String.join(",",share(jo,"0.01"),share(sam,"999999999999999.98")));
		var subset = call(alice,path,"POST",key,custom,200);
		assertThat(subset.path("allocations").size()).isEqualTo(2);
		assertThat(subset.at("/allocations/0/participantId").asString()).isEqualTo(sam);
		assertThat(subset.at("/allocations/0/amount").asString()).isEqualTo("999999999999999.98");
		var percentages = PREVIEW.formatted("PERCENTAGE","0.05",
				String.join(",",share(jo,"33.334"),share(sam,"33.333"),share(owner,"33.333")));
		var split = call(alice,path,"POST",key,percentages,200);
		assertThat(split.at("/allocations/0/amount").asString()).isEqualTo("0.02");
		assertThat(split.at("/allocations/1/amount").asString()).isEqualTo("0.01");
		assertThat(split.at("/allocations/2/amount").asString()).isEqualTo("0.02");
		assertThat(count("command_receipts")).isEqualTo(3);
		assertThat(count("financial_transactions")).isZero();
		assertThat(count("journal_lines")).isZero();
	}

	@Test
	void rejectsInvalidTotalsDuplicatesAndParticipantsOutsideTheEvent() throws Exception {
		var event = "events/" + create(alice,"events",randomUUID(),DINNER);
		var other = "events/" + create(alice,"events",randomUUID(),DINNER);
		var owner = get(alice,event).at("/participants/0/id").asString();
		var outsider = get(alice,other).at("/participants/0/id").asString();
		var path = event + "/split-preview";
		var valid = PREVIEW.formatted("EQUAL","1",share(owner));
		call(bob,path,"POST",randomUUID(),valid,404);
		for (var invalid : java.util.List.of(valid.replace(owner,outsider),valid.replace("\"1\"","1"),
				PREVIEW.formatted("EQUAL","1",""),PREVIEW.formatted("EQUAL","0",share(owner)),
				PREVIEW.formatted("EQUAL","1",share(owner)+","+share(owner)),
				PREVIEW.formatted("EQUAL","1",share(owner,"1")),
				PREVIEW.formatted("CUSTOM","1",share(owner,"1.000")),
				PREVIEW.formatted("CUSTOM","1",share(owner,"0.99")),
				PREVIEW.formatted("CUSTOM","1",share(owner,"-1")),
				PREVIEW.formatted("PERCENTAGE","1",share(owner,"99.999")),
				PREVIEW.formatted("PERCENTAGE","1",share(owner,"100.001")),
				PREVIEW.formatted("PERCENTAGE","1",share(owner)))) {
			call(alice,path,"POST",randomUUID(),invalid,400);
		}
	}
}
