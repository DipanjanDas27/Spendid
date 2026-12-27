package com.spendid.imports;

import static com.spendid.imports.StatementReader.invalid;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.spendid.accounts.api.PostingAccounts;
import com.spendid.accounts.api.StatementAccounts;
import com.spendid.identity.api.CurrentOwner;
import com.spendid.imports.ImportModels.Direction;
import com.spendid.imports.ImportModels.Normalized;
import com.spendid.imports.ReviewModels.*;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Result;
import com.spendid.transactions.api.ManualPosting;
import com.spendid.transactions.api.PostingLedger;
import com.spendid.transactions.api.StatementLedger;
import com.spendid.transactions.api.Transfer;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
class StatementReview {
	private final CurrentOwner owner;
	private final JdbcTemplate db;
	private final ObjectMapper mapper;
	private final StatementMatches matches;
	private final StatementAccounts accounts;
	private final StatementLedger ledger;
	private final PostingAccounts assets;
	private final PostingLedger postings;
	private final CommandLog commands;

	StatementReview(CurrentOwner owner, JdbcTemplate db, ObjectMapper mapper, StatementMatches matches,
			StatementAccounts accounts, StatementLedger ledger, PostingAccounts assets, PostingLedger postings,
			CommandLog commands) {
		this.owner = owner;
		this.db = db;
		this.mapper = mapper;
		this.matches = matches;
		this.accounts = accounts;
		this.ledger = ledger;
		this.assets = assets;
		this.postings = postings;
		this.commands = commands;
	}

	@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
	public Reconciliation reconcile(UUID account, LocalDate from, LocalDate to) {
		return matches.reconcile(account,from,to);
	}

	private String version(Evidence evidence) {
		return HexFormat.of().formatHex(ImportService.hash(mapper.writeValueAsBytes(evidence)));
	}

	@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
	public Review review(UUID id) {
		var evidence = matches.matches(matches.find(id));
		var history = db.query("""
				select to_jsonb(s)-'user_id' from statement_reviews s where user_id=? and record_id=? order by sequence_id
				""",(rs,i) -> mapper.readTree(rs.getString(1)),owner.requireId(),id);
		return new Review(version(evidence),evidence,history);
	}

	@Transactional
	public Result decide(UUID id, UUID key, Decision decision) {
		var user = owner.requireId();
		var reviewId = UUID.randomUUID();
		db.query("select pg_advisory_xact_lock(hashtextextended(?, 924))", rs -> {},user.toString());
		return commands.execute(CommandLog.Operation.REVIEW_STATEMENT,key,reviewId,List.of(id,decision),fingerprint -> {
			var row = matches.find(id);
			if (!row.status().equals("PENDING_REVIEW")) throw conflict("Row already resolved");
			var action = decision.action();
			boolean personal = action==Action.INCOME || action==Action.EXPENSE;
			boolean transfer = action==Action.TRANSFER;
			if ((action==Action.EDIT)!=(decision.correction()!=null)
					|| (action==Action.LINK)!=(decision.transactionId()!=null)
					|| transfer!=(decision.otherAccountId()!=null)
					|| (!personal && (decision.categoryId()!=null || decision.payeeId()!=null))) {
				throw invalid("Fields do not match review action");
			}
			var data = row.data();
			if (action==Action.EDIT) {
				if (!decision.correction().path("amount").isString()) throw invalid("Provide a decimal string");
				try {
					data = corrected(row.accountId(),mapper.treeToValue(decision.correction(),Normalized.class));
				} catch (tools.jackson.core.JacksonException ex) {
					throw invalid("Invalid correction fields");
				}
			} else if (action!=Action.IGNORE && !row.issues().isEmpty()) throw conflict("Resolve flagged data first");

			UUID asset = null;
			UUID other = null;
			var account = row.accountId();
			var target = decision.otherAccountId();
			if (personal || transfer) {
				if (account.equals(target)) throw invalid("Transfer accounts must differ");
				if (target!=null && target.compareTo(account)<0) other = assets.lockAsset(target,data.date());
				asset = assets.lockAsset(account,data.date());
				if (target!=null && other==null) other = assets.lockAsset(target,data.date());
			}
			var transaction = decision.transactionId();
			if (transaction!=null) {
				var movement = ledger.lockMovement(accounts.statementAsset(account),transaction);
				if (row.signed().compareTo(new BigDecimal(movement.signedAmount()))!=0) {
					throw invalid("Account movement does not match");
				}
			}
			var evidence = matches.matches(row);
			if (!version(evidence).equals(decision.version())) throw conflict("Reload changed matches");
			if (personal || transfer) {
				if ((!evidence.ledger().isEmpty() || !evidence.statements().isEmpty())
						&& !Boolean.TRUE.equals(decision.reviewedMatches())) {
					throw conflict("Review possible matches before creating a distinct movement");
				}
				transaction = UUID.randomUUID();
			}
			if (transaction!=null && data.sourceId()!=null) {
				if (data.sourceId().length()>512) throw invalid("Correct oversized bank identifier");
				var claimed = db.queryForList("""
						select transaction_id from statement_identifiers where user_id=? and account_id=? and source_id=?
						""",UUID.class,user,account,data.sourceId());
				if (claimed.isEmpty()) {
					db.update("insert into statement_identifiers(user_id,account_id,source_id,transaction_id) values (?,?,?,?)",
							user,account,data.sourceId(),transaction);
				} else if (!claimed.getFirst().equals(transaction)) {
					throw conflict("Link the existing bank transaction or correct the source ID");
				}
			}
			if (personal || transfer) {
				var amount = mapper.valueToTree(data.amount());
				boolean out = data.direction()==Direction.DEBIT;
				if (transfer) {
					var body = new Transfer(out ? account : target,out ? target : account,data.date(),"INR",amount,data.description());
					postings.transfer(transaction,out ? asset : other,out ? other : asset,body,reviewId,fingerprint,null);
				} else {
					if (out!=(action==Action.EXPENSE)) throw invalid("Classification conflicts with statement direction");
					var body = new ManualPosting(ManualPosting.Kind.valueOf(action.name()),account,data.date(),"INR",amount,
							data.description(),decision.payeeId(),List.of(new ManualPosting.Split(decision.categoryId(),amount)));
					postings.post(transaction,asset,body,reviewId,fingerprint,null);
				}
			}
			db.update("""
					insert into statement_reviews(id,user_id,record_id,action,transaction_id,normalized_data,evidence,reason)
					values (?,?,?,?,?,?::jsonb,?::jsonb,?)
					""",reviewId,user,id,action.name(),transaction,mapper.writeValueAsString(data),
					mapper.writeValueAsString(evidence),decision.reason());
		});
	}

	private Normalized corrected(UUID account, Normalized data) {
		if ((data.sourceId()!=null && data.sourceId().length()>512) || data.date()==null || data.date().isBefore(accounts.openedOn(account)) || data.date().isAfter(owner.today())
				|| data.description()==null || data.description().isBlank() || !"INR".equals(data.currency())
				|| data.direction()==null || data.amount()==null || !data.amount().matches("[0-9]{1,15}([.][0-9]{1,2})?")
				|| new BigDecimal(data.amount()).signum()<=0) {
			throw invalid("Provide a complete valid INR movement");
		}
		return new Normalized(data.date(),data.description().strip(),new BigDecimal(data.amount()).setScale(2).toPlainString(),
				data.direction(),"INR",clean(data.sourceId()),clean(data.reference()));
	}

	private static @Nullable String clean(@Nullable String text) {
		return text==null || text.isBlank() ? null : text.strip();
	}

	private static ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT,message);
	}
}
