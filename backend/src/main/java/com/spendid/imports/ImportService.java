package com.spendid.imports;

import static com.spendid.imports.StatementReader.invalid;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.imports.ImportModels.*;
import com.spendid.operations.api.CommandLog;
import com.spendid.operations.api.CommandLog.Operation;
import com.spendid.operations.api.CommandLog.Result;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
class ImportService {
	private final JdbcTemplate db;
	private final CurrentOwner owner;
	private final CommandLog commands;
	private final ObjectMapper mapper;

	ImportService(JdbcTemplate db, CurrentOwner owner, CommandLog commands, ObjectMapper mapper) {
		this.db = db;
		this.owner = owner;
		this.commands = commands;
		this.mapper = mapper;
	}

	static byte[] hash(byte[] bytes) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(bytes);
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	@Transactional
	public Result stage(UUID account, UUID key, String filename, byte[] bytes, Mapping mapping, Parsed parsed) {
		var user = owner.requireId();
		var digest = hash(bytes);
		var hex = HexFormat.of().formatHex(digest);
		var settings = mapper.writeValueAsString(mapping);
		// Serialize uploads and review decisions per owner so overlapping files cannot change mid-review.
		db.query("select pg_advisory_xact_lock(hashtextextended(?, 924))", rs -> {}, user.toString());
		var existing = db.query("""
				select id,mapping=?::jsonb and source_format=? compatible from import_batches
				where user_id=? and account_id=? and file_hash=?
				""", (rs, row) -> {
			if (!rs.getBoolean("compatible")) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "File already staged with a different mapping");
			}
			return rs.getObject("id",UUID.class);
		}, settings, parsed.format(), user, account, digest);
		var id = existing.isEmpty() ? UUID.randomUUID() : existing.getFirst();
		return commands.execute(Operation.IMPORT_STATEMENT,key,id,List.of(account,hex,parsed.format(),mapping), ignored -> {
			if (!existing.isEmpty()) {
				return;
			}
			db.update("""
					insert into import_batches(id,user_id,account_id,file_name,file_hash,source_format,sheet_name,headers,mapping)
					values (?,?,?,?,?,?,?,?::jsonb,?::jsonb)
					""", id,user,account,filename,digest,parsed.format(),parsed.sheet(),mapper.writeValueAsString(parsed.headers()),settings);
			db.batchUpdate("""
					insert into imported_records(user_id,batch_id,source_row,raw_data,normalized_data,issues)
					values (?,?,?,?::jsonb,?::jsonb,?::jsonb)
					""", parsed.records(), 250, (ps, row) -> {
				ps.setObject(1,user);
				ps.setObject(2,id);
				ps.setInt(3,row.sourceRow());
				ps.setString(4,mapper.writeValueAsString(row.raw()));
				ps.setString(5,mapper.writeValueAsString(row.normalized()));
				ps.setString(6,mapper.writeValueAsString(row.issues()));
			});
		});
	}

	private static final String BATCHES = """
			select b.id,b.account_id,b.file_name,b.source_format,b.sheet_name,b.imported_at,b.headers,b.mapping,
			       count(*) filter(where r.processing_status='PENDING_REVIEW') pending,count(*) row_count,count(*) filter(where r.issues<>'[]'::jsonb) flagged_count
			from import_batches b join statement_rows r on (r.user_id,r.batch_id)=(b.user_id,b.id)
			where b.user_id=?
			""";

	private Batch batch(ResultSet rs) throws SQLException {
		return new Batch(rs.getObject("id", UUID.class),rs.getObject("account_id", UUID.class),
				rs.getString("file_name"),rs.getString("source_format"),rs.getString("sheet_name"),
				rs.getTimestamp("imported_at").toInstant(),rs.getInt("pending")==0 ? "REVIEWED" : "PENDING_REVIEW",rs.getInt("row_count"),rs.getInt("flagged_count"));
	}

	@Transactional(readOnly = true)
	public List<Batch> list() {
		return db.query(BATCHES + " group by b.id order by b.imported_at desc,b.id",
				(rs,row) -> batch(rs), owner.requireId());
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Detail detail(UUID id, int limit, int offset) {
		if (limit < 1 || limit > 100 || offset < 0) {
			throw invalid("Invalid page bounds");
		}
		var user = owner.requireId();
		var info = db.query(BATCHES + " and b.id=? group by b.id", (rs,row) -> new Detail(batch(rs),
				mapper.readTree(rs.getString("headers")),mapper.readTree(rs.getString("mapping")),List.of(),false),
				user,id).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		var rows = db.query("""
				select id,source_row,raw_data,normalized_data,issues,processing_status,transaction_id from statement_rows
				where user_id=? and batch_id=? order by source_row limit ? offset ?
				""", (rs,row) -> new ReviewRow(rs.getObject("id",UUID.class),rs.getInt("source_row"),
				mapper.readTree(rs.getString("raw_data")),mapper.readTree(rs.getString("normalized_data")),
				mapper.readTree(rs.getString("issues")),rs.getString("processing_status"),rs.getObject("transaction_id",UUID.class)),user,id,limit,offset);
		return new Detail(info.batch(),info.headers(),info.mapping(),rows,(long) offset+rows.size()<info.batch().rowCount());
	}
}
