package com.spendid.transactions;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.spendid.identity.api.CurrentOwner;
import com.spendid.transactions.api.ReportLedger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
record JdbcReportLedger(JdbcTemplate db, CurrentOwner owner) implements ReportLedger {
	@Override
	public List<Category> categories(LocalDate from, LocalDate to) {
		return db.query("""
				select a.kind,c.id,c.name,sum(case when a.kind='GENERAL_INCOME' then l.credit_amount-l.debit_amount
				    else l.debit_amount-l.credit_amount end)
				from journal_lines l join financial_transactions t on (t.user_id,t.id)=(l.user_id,l.journal_entry_id)
				join ledger_accounts a on (a.user_id,a.id)=(l.user_id,l.ledger_account_id)
				left join categories c on (c.user_id,c.id)=(l.user_id,l.category_id)
				where t.user_id=? and t.effective_date between ? and ?
				and a.kind in ('GENERAL_INCOME','GENERAL_EXPENSE') and t.kind<>'REVERSAL'
				and not exists(select from financial_transactions r where r.user_id=t.user_id and r.reversal_of=t.id)
				group by a.kind,c.id,c.name order by a.kind,c.name,c.id
				""",(rs,i) -> new Category(rs.getString(1).substring(8),rs.getObject(2,UUID.class),
				rs.getString(3),rs.getBigDecimal(4).setScale(2).toPlainString()),owner.requireId(),from,to);
	}

	@Override
	public Map<String,String> positions() {
		Map<String,String> result = new HashMap<>();
		db.query("""
				select a.kind,sum(case when a.kind in ('EVENT_PAYABLE','LOAN_PAYABLE')
				    then l.credit_amount-l.debit_amount else l.debit_amount-l.credit_amount end)
				from journal_lines l join ledger_accounts a on (a.user_id,a.id)=(l.user_id,l.ledger_account_id)
				where l.user_id=? and a.kind in ('BANK','CASH','EVENT_PAYABLE','EVENT_RECEIVABLE','LOAN_RECEIVABLE','LOAN_PAYABLE')
				group by a.kind
				""",rs -> { result.put(rs.getString(1),rs.getBigDecimal(2).setScale(2).toPlainString()); },owner.requireId());
		for (var kind : List.of("BANK","CASH","EVENT_PAYABLE","EVENT_RECEIVABLE","LOAN_RECEIVABLE","LOAN_PAYABLE")) {
			result.putIfAbsent(kind,"0.00");
		}
		return result;
	}
}
