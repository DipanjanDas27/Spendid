package com.spendid.sharedevents;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.sharedevents.EventModels.AddParticipant;
import com.spendid.sharedevents.EventModels.Balances;
import com.spendid.sharedevents.EventModels.Create;
import com.spendid.sharedevents.EventModels.Event;
import com.spendid.sharedevents.EventModels.Participant;
import com.spendid.sharedevents.EventModels.Split;
import com.spendid.sharedevents.EventModels.SplitRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class EventService {
	private final CurrentOwner owner;
	private final JdbcTemplate db;
	private final CommandLog commands;

	EventService(CurrentOwner owner, JdbcTemplate db, CommandLog commands) {
		this.owner = owner;
		this.db = db;
		this.commands = commands;
	}

	@Transactional
	public Result create(UUID key, Create request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.CREATE_EVENT, key, id, request, ignored -> {
			db.update("""
					insert into shared_events(id,user_id,name,description,event_date) values (?,?,?,?,?)
					""", id, user, request.name().strip(), request.description(), request.eventDate());
			db.update("""
					insert into event_participants(id,user_id,event_id,name,participant_type,position)
					values (gen_random_uuid(),?,?,?,'OWNER',0)
					""", user, id, request.ownerName().strip());
		});
	}

	@Transactional
	public Result add(UUID event, UUID key, AddParticipant request) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.ADD_PARTICIPANT, key, id, List.of(event, request), ignored -> {
			// Serialize position assignment on this event before reading the current maximum.
			if (db.update("update shared_events set updated_at=clock_timestamp() where user_id=? and id=?",
					user, event) == 0) {
				throw new ResponseStatusException(HttpStatus.NOT_FOUND);
			}
			db.update("""
					insert into event_participants(id,user_id,event_id,name,contact_reference,participant_type,position)
					select ?,?,?,?,?,'EXTERNAL',max(position)+1 from event_participants
					where user_id=? and event_id=?
					""", id, user, event, request.name().strip(), request.contactReference(), user, event);
		});
	}

	@Transactional(readOnly = true)
	public List<Event> list() {
		return load(null);
	}

	@Transactional(readOnly = true)
	public Event get(UUID id) {
		return load(id).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@Transactional(readOnly = true)
	public Split preview(UUID event, SplitRequest request) {
		return ExpenseSplitter.calculate(get(event).participants(), request);
	}

	/** Acquire before reading outstanding amounts or reversing an expense or payment. */
	void lockPayments(UUID event) {
		if (db.queryForList("select id from shared_events where user_id=? and id=? for no key update",
				UUID.class, owner.requireId(), event).isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
	}

	private List<Event> load(@Nullable UUID id) {
		return db.query("""
				select e.id,e.name,e.description,e.event_date,e.status,p.id participant_id,p.name participant_name,
				       p.contact_reference,p.participant_type,p.position
				from shared_events e join event_participants p on (p.user_id,p.event_id)=(e.user_id,e.id)
				where e.user_id=? and (?::uuid is null or e.id=?)
				order by e.created_at desc,e.id,p.position
				""", rs -> {
			List<Event> events = new ArrayList<>();
			while (rs.next()) {
				var event = rs.getObject("id", UUID.class);
				if (events.isEmpty() || !events.getLast().id().equals(event)) {
					events.add(new Event(event, rs.getString("name"), rs.getString("description"),
							rs.getObject("event_date", LocalDate.class), rs.getString("status"), new ArrayList<>()));
				}
				events.getLast().participants().add(new Participant(rs.getObject("participant_id", UUID.class),
						rs.getString("participant_name"), rs.getString("contact_reference"),
						rs.getString("participant_type"), rs.getInt("position")));
			}
			return events;
		}, owner.requireId(), id, id);
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Balances balances(UUID id) {
		var balances = new EventBalances(get(id).participants());
		// Sum each payer's allocations, including their own, to count each payment exactly once.
		db.query("""
				select e.payer_id,a.participant_id,sum(a.allocated_amount) amount, sum(coalesce(s.paid,0)) settled
				from event_expenses e
				join event_expense_allocations a on (a.user_id,a.event_id,a.expense_id)=(e.user_id,e.event_id,e.id)
				left join event_paid_shares s on (s.user_id,s.event_id,s.expense_id,s.participant_id)
				    =(a.user_id,a.event_id,a.expense_id,a.participant_id)
				join event_participants p on (p.user_id,p.event_id,p.id)=(e.user_id,e.event_id,e.payer_id)
				join event_participants d on (d.user_id,d.event_id,d.id)=(a.user_id,a.event_id,a.participant_id)
				where e.user_id=? and e.event_id=? and not exists (
				    select from event_expense_reversals r where r.user_id=e.user_id and r.expense_id=e.id)
				group by e.payer_id,a.participant_id,p.position,d.position
				order by d.position,p.position
				""", rs -> {
			balances.add(rs.getObject("payer_id", UUID.class), rs.getObject("participant_id", UUID.class),
					rs.getBigDecimal("amount"), rs.getBigDecimal("settled"));
		}, owner.requireId(), id);
		return balances.result();
	}
}
