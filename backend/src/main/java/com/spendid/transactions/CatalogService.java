package com.spendid.transactions;

import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.CategoryChoices;
import com.spendid.transactions.api.ManualPosting;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.CatalogModels.Kind;
import com.spendid.transactions.CatalogModels.NewCategory;
import com.spendid.transactions.CatalogModels.Category;
import com.spendid.transactions.CatalogModels.NewPayee;
import com.spendid.transactions.CatalogModels.Payee;
import com.spendid.transactions.CatalogModels.EditCategory;
import com.spendid.transactions.CatalogModels.EditPayee;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
class CatalogService implements CategoryChoices {
	private final CurrentOwner owner;
	private final JdbcTemplate db;
	private final CommandLog commands;

	CatalogService(CurrentOwner owner, JdbcTemplate db, CommandLog commands) {
		this.owner = owner;
		this.db = db;
		this.commands = commands;
	}

	@Transactional(readOnly = true)
	public List<Category> categories() {
		return db.query("""
				select id,name,kind,parent_id,is_active from categories where user_id=? order by kind,name,id
				""", (rs, row) -> new Category(rs.getObject(1, UUID.class), rs.getString(2),
				Kind.valueOf(rs.getString(3)), rs.getObject(4, UUID.class), rs.getBoolean(5)), owner.requireId());
	}

	@Override
	@Transactional(readOnly = true)
	public List<Choice> active(ManualPosting.Kind kind) {
		return db.query("""
				select id,name from categories where user_id=? and kind=? and is_active order by name,id
				""", (rs,i) -> new Choice(rs.getObject(1,UUID.class),rs.getString(2)),owner.requireId(),kind.name());
	}

	public Result createCategory(UUID key, NewCategory body) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.CREATE_CATEGORY, key, id, body, ignored -> {
			if (body.parentId() != null) {
				var parents = db.query("""
						select kind,is_active from categories where user_id=? and id=? for share
						""", (rs, row) -> rs.getBoolean(2) && body.kind().name().equals(rs.getString(1)),
						user, body.parentId());
				if (parents.isEmpty()) {
					throw new ResponseStatusException(HttpStatus.NOT_FOUND);
				}
				if (!parents.getFirst()) {
					throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an active parent of the same kind");
				}
			}
			db.update("insert into categories(id,user_id,name,kind,parent_id) values (?,?,?,?,?)",
					id, user, body.name().strip(), body.kind().name(), body.parentId());
		});
	}

	public Result editCategory(UUID id, UUID key, EditCategory body) {
		var user = owner.requireId();
		return commands.execute(Operation.UPDATE_CATEGORY, key, id, List.of(id, body), ignored -> {
			int changed = db.update("""
					update categories set name=?,is_active=?,updated_at=clock_timestamp() where user_id=? and id=?
					""", body.name().strip(), body.active(), user, id);
			requireFound(changed);
		});
	}

	@Transactional(readOnly = true)
	public List<Payee> payees() {
		return db.query("""
				select id,name,payee_type,is_active from payees where user_id=? order by name,id
				""", (rs, row) -> new Payee(rs.getObject(1, UUID.class), rs.getString(2),
				rs.getString(3), rs.getBoolean(4)), owner.requireId());
	}

	public Result createPayee(UUID key, NewPayee body) {
		var user = owner.requireId();
		var id = UUID.randomUUID();
		return commands.execute(Operation.CREATE_PAYEE, key, id, body, ignored ->
				db.update("insert into payees(id,user_id,name,payee_type) values (?,?,?,?)",
						id, user, body.name().strip(), body.type()));
	}

	public Result editPayee(UUID id, UUID key, EditPayee body) {
		var user = owner.requireId();
		return commands.execute(Operation.UPDATE_PAYEE, key, id, List.of(id, body), ignored ->
				requireFound(db.update("""
						update payees set name=?,payee_type=?,is_active=?,updated_at=clock_timestamp()
						where user_id=? and id=?
						""", body.name().strip(), body.type(), body.active(), user, id)));
	}

	private static void requireFound(int changed) {
		if (changed == 0) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
	}
}
