# Phase 2 ledger review

The [decision register](architecture-decisions.md) records the approved first-release scope. Phase 2 covers the ledger foundation.

## Approved scope and isolation tests

ADR-011 through ADR-013 establish exact INR paise, Hibernate validation with Flyway migrations and multiple private ledgers per deployment. The following acceptance cases are planned.

| Stage | Two-user test | Expected result |
|---|---|---|
| Phase 2 database | Create identical ledger codes for two owners, then repeat one within the same owner. | Only the within-owner duplicate fails. |
| Phase 2 database | Link A's journal line to B's asset, then try to reverse B's journal as A. | Both operations fail and leave both ledgers unchanged. |
| Phase 3 onward | Authenticate as A and supply B's identifiers in reads, writes and filters. | No private data from B is returned or modified. |
| Reporting | Give A and B separate balances and query A's totals. | Only A's postings contribute, including when account names coincide. |

## Core chart and posting examples

Each owner has a separate chart. Each tracked bank or cash account maps to its own debit-normal asset account. ADR-014 approves General Income (credit-normal) and General Expense (debit-normal) with separate categories. ADR-015 approves Opening Balance Equity (credit-normal).

Opening acceptance cases: reject INR -0.01 atomically, accept zero without a journal and post INR 0.01 exactly once even on retry. Verify that correcting a positive opening to zero reverses the original without a zero-value journal. None of these actions contributes to income, expenses or cash flow.

Reporting acceptance case for ADR-014: record two separate bank payments of INR 500 for food and INR 1,000 for travel. Expect two canonical transactions and two balanced journals. The two General Expense debits total INR 1,500. Category totals must reconcile to that amount without counting the bank credits again.

| Event | Debit | Credit | Effect and linked records |
|---|---|---|---|
| Record an existing positive opening amount | Account asset | Opening equity | Initial position, no new cash flow. Link to the account once. |
| Receive income | Receiving asset | Income | External inflow. Link the income category and optional payee. |
| Pay an ordinary expense | Expense | Paying asset | External outflow. Link the expense category and optional payee. |
| Transfer between own accounts | Destination asset | Source asset | One transfer linking two distinct accounts. No income or expense. |
| Withdraw cash or redeposit it | Cash or bank destination | Bank or cash source | Same transfer rule. Requires a tracked cash account. |
| Correct a posting in full | Each original credit | Each original debit | Link the inverse to the original. No new real cash movement. Link a replacement if needed. |

For example, opening a bank account at 1,000, moving 200 to cash and spending 50 in cash leaves 800 in the bank and 150 in cash. Consolidated assets are 950, external outflow is 50 and income is zero. A full correction undoing only the expense restores cash to 200. A merchant refund is a separate real movement under ADR-018.

## Release decisions

See [ADR-016 through ADR-025](architecture-decisions.md#2-first-release-decisions). Phase 2 implements database constraints for openings, ordinary income and expense, transfers and full reversals. Linked refunds, API replay, application validation and other domain workflows follow in their owning phases.

## Common posting requirements

For each row, commit the owner-scoped operation key, canonical record, domain links, journal, lines and audit information together. Record the actor, recording time and effective date. A failed operation leaves no posted effects. An identical retry returns the original result. A reused key with different input should fail. Separate legitimate payments can share a date and amount.

Preserve original lines on correction. Include both the original and inverse in ledger sums, even if the original is labelled reversed. Excluding the original while counting its inverse would reverse the effect twice. Derive posted balances solely from journal lines, including the opening journal exactly once.

## Schema gaps and PostgreSQL acceptance cases

| Risk in the conceptual model | Proposed check before accepting a migration |
|---|---|
| A fixed numeric scale can round incoming values before validation | On PostgreSQL 18.7, `1.23001::numeric(19,4)` returned `1.2300`, which passed a two-decimal test. For exact paise, validate the original decimal in Java and consider a domain over unconstrained NUMERIC with explicit finite range and precision checks. Test excess digits beyond both the currency and storage scales, nonfinite values and overflow. |
| Independent foreign keys allow mixed owners or currencies | Carry owner and currency through the ledger references. Reject another owner's account, journal, transaction or reversal target. Reject currency mismatches and mapping a bank account to a non-asset. |
| A unique journal reference enforces at most one journal | At commit reject posted transactions with no journal, empty journals, missing counterpart lines, both sides positive, negative amounts and unequal totals. Test valid multi-line entries. |
| Later writes can invalidate an earlier balance check | Reject inserts into posted journals, edits, deletes and line reassignment. Serialize competing changes to the same journal and test with independent connections. |
| Reversal links alone do not ensure a valid inverse | Reject self-reference, a second full reversal and mismatched accounts or amounts. Race two corrections and verify only one commits. |
| Retry rules lack a persistence model | Race equal keys, retry after rollback, reject changed payloads and verify independent owners can use the same key. |
| Transfers can be misclassified even when balanced | Reject same-account transfers and pure transfers containing income or expense lines. Verify the example balances and report totals above. |

Run commit-time tests against disposable PostgreSQL using explicit commits. A test that always rolls back can miss deferred constraint failures. Verify both a clean install and a second migration run. No production or local development records are required.
