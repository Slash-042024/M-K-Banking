# Banking Account & Fee Processing System
## Developer implementation specification

| | |
|---|---|
| Architecture owner | Michael Birkert |
| Status | Build specification for a simulated banking backend |
| Companion documents | [Design decisions and rationale](Banking_Project_Description_and_Decisions.md) · [Architecture diagrams](Banking_Architecture_Diagrams.md) |

Build one Java application that accepts synthetic activity for checking and savings accounts, maintains balances, and explains each fee or decline. Deliver it in three increments: a testable Java core, a Spring Boot REST API, and PostgreSQL persistence. The same domain rules must run in all three.

**How to use this document.** The policy table and account behaviors below are the owner's decisions. The HTTP names, schema, locking protocol, and sample data conventions are proposed implementation defaults. Use them as the reference design. Record any change to customer-visible behavior in the decision record and update its acceptance case.

## 1. Account behavior and fees

Use one `Account` with an `AccountType` of `CHECKING` or `SAVINGS`. It owns its balance and exposes operations that enforce the policies below. Use one immutable posted transaction model with a type describing the operation. Food, utilities, and bills are optional purchase categories and have no effect on fee eligibility. Represent all money with `BigDecimal`.

| Operation | Approval and balance effect | Fee effect |
|---|---|---|
| Ordinary deposit or direct deposit | Credit the positive amount to either account, including accounts below zero. | Only transactions classified as direct deposits count toward the checking waiver. All direct-deposit sources qualify. |
| ATM withdrawal | Either account must cover the full amount. Debit it on approval. | No overdraft fee. Exact funds leaves zero. |
| Savings withdrawal or purchase | Require full funds. An insufficient balance declines the request and leaves the balance unchanged. | No overdraft fee. |
| Checking purchase | Starting balance must be greater than zero. An approved purchase may exceed that balance. | If the purchase takes checking below zero, charge $35 unless this account already incurred an overdraft fee that Chicago banking date. |
| Checking statement close | Waive $12 when closing balance is at least $1,500 **or** period direct deposits total at least $1,000. Otherwise post $12 in full. | A maintenance fee can take checking below zero. It never generates a second fee. |
| Savings statement close | Waive $5 when closing balance is at least $500. Otherwise post $5 in full, even when the debit makes savings negative. | No overdraft fee. |

The balance test uses the statement closing balance **before** posting that statement's fee. The daily overdraft limit resets at local midnight in `America/Chicago`. Deposits, declines, and fee postings cannot trigger purchase overdraft charges. A declined operation returns a reason the caller can display.

## 2. Java component contracts

| Component | Contract |
|---|---|
| Controller | Parse input and translate the service outcome into an HTTP response. |
| BankingService | Load the account and history, invoke account operations, assemble evaluation facts, post any required fee, and commit the complete operation. |
| Account | Approve or decline a requested operation and update its private balance. Only service-initiated fee postings may use the maintenance exception. |
| FeeCalculator | Evaluate the registered rules and return their decisions. Adding a policy normally requires one new rule, its registration, and its tests. |
| FeeRule | Expose one method, `FeeResult evaluate(FeeContext context)`. Evaluate supplied facts without I/O or balance changes. Reject invalid required facts as errors. |
| Repository interfaces | Retrieve accounts, posted transactions, close-period facts and prior assessments. An in-memory adapter serves the first increment. A PostgreSQL adapter implements the same behavior. |

Use two immutable contexts. A transaction context carries account type, operation type, amount, before/after balances **before fees**, banking date, and the account's overdraft count for that date. A statement context carries account type, stable period identity, pre-fee closing balance, and qualifying direct-deposit total. Each context identifies its trigger.

Return a fee type, status, amount, and readable reason. A positive `CHARGE_REQUIRED` authorizes the service to post the fee. `WAIVED` carries zero when the applicable rule's threshold or daily limit prevents a charge. `NOT_APPLICABLE` carries zero when the event falls outside the rule. For example, a purchase ending at zero has no overdraft event. A missing closing balance is an evaluation error. Keep a decline, a fee decision, and the processing state of a statement assessment distinct.

## 3. Posting and statement workflows

**Post a transaction.** Validate the command, lock the account, read its current balance, and ask the account to apply the operation. On decline return the reason without creating a posted transaction. On approval capture the balance after the operation, evaluate rules, apply any required fee once, and save the operation, linked fee debit, and final balance in one commit. On failure roll back the entire operation. Return an approval only after commit.

**Close a statement.** Resolve the account's configured statement period. Validate its dates and cutoff. Use the stable identity `(accountId, statementPeriodId, MONTHLY_MAINTENANCE)`. Lock the account and inspect the assessment. A matching completed assessment returns its original result, including a waiver. Conflicting timestamps for the same period, missing close metadata, or evidence of a partial posting require a review flag and no new debit. For a fresh, valid period compute closing facts, evaluate the applicable maintenance rule, and persist the assessment, facts, any fee debit, and updated balance together.

**Proposed period convention for the simulator.** Seed non-overlapping monthly periods per account with explicit start and close instants. Use the half-open interval `[start, close)`. Reject an early close. Use server-assigned posting instants and an injected clock. A deposit at the cutoff belongs to the next period. For delayed close, reconstruct the balance from all postings strictly before the cutoff and sum direct deposits in the interval. Debit the account's current balance when the fee posts. Save the evaluated facts so a retry can replay the original assessment. Process periods in order. Confirm this convention with the owner before finalizing the API.

## 4. Reference HTTP contract

The proposed simulator starts accounts at zero and seeds their statement periods. Fund them through deposits so the history explains every cent. For the first build, use USD amount strings with up to two fractional digits and a positive value. Return two decimal places. Reject excess precision without rounding. These are integration defaults for review.

| Method and path | Input | Success or business outcome |
|---|---|---|
| POST /accounts | accountType | 201 with accountId, accountType, balance |
| GET /accounts/{id} | — | 200 with current account state |
| POST /accounts/{id}/transactions | type and amount, optional category | 201 with transactionId, final balance, fee result for the operation; 422 for a decline |
| GET /accounts/{id}/transactions | — | 200 with posted credits and debits, including linked fee entries, in posting order |
| POST /accounts/{id}/statements/{periodId}/assess | Account and period from path | 201 for a new assessment, 200 for completed replay, 409 for review or conflicting period state |

Public transaction types are DEPOSIT, DIRECT_DEPOSIT, ATM_WITHDRAWAL, PURCHASE and SAVINGS_WITHDRAWAL. Reject an account-specific type on the wrong account. FEE is internal. Invalid amounts, malformed bodies, and unsupported inputs return 400. Unknown accounts or periods return 404. Errors include a stable code and a readable message. The monthly retry guarantee covers the assessment endpoint. Transaction-command deduplication is a separate design decision; clients should avoid automatic retries of ambiguous purchase responses.

**Example.** Given checking at $20 and no overdraft charge today, submit the following to its transactions endpoint.

```json
{"type":"PURCHASE","amount":"50.00","category":"FOOD"}
```

Expected 201 response using example identifiers:

```json
{
  "transactionId": "txn-101",
  "balance": "-65.00",
  "fee": {
    "feeType": "OVERDRAFT",
    "status": "CHARGE_REQUIRED",
    "amount": "35.00",
    "reason": "The purchase took checking below zero."
  }
}
```

A subsequent purchase while still negative returns 422 with code `PURCHASE_REQUIRES_POSITIVE_BALANCE` and message “A checking purchase requires a starting balance above $0.” The balance stays at −$65.

## 5. PostgreSQL reference design

| Relation | Minimum data and invariants |
|---|---|
| account | Primary key, type, current balance. Allow negative balances. |
| posted_transaction | Primary key, account foreign key, operation type, positive amount, direction, posting instant and stable posting order. Fee debits reference their source purchase or assessment. Index account and posting time for close and history queries. |
| statement_period | Stable period ID, account foreign key, start instant and close instant. Require start before close, immutable bounds after use, and non-overlapping periods per account. |
| fee_assessment | Account and period references, assessment type, processing state, assessed time, closing balance, deposit total, fee decision and reason. Unique on account, period and assessment type. Completed waivers also occupy the key. |
| review flag | Account, available period reference, time, reason, and resolution state. Persist the hold independently of any rolled-back charge. Repeated requests while on hold must return the same hold. |

Use decimal storage for money, instant-aware timestamps for events, and a local date for the fee's banking date. Give overdraft debits a unique index on account and banking date restricted to overdraft fee rows. Enforce at most one maintenance debit per assessment and one overdraft debit per source purchase. Enforce matching accounts on source links. A paid fee must reference exactly one source. A waived result creates no debit.

Serialize balance-changing operations for an account by locking its account row inside one database transaction, then assigning posting time, reading history and writing results under that lock. All posting paths must follow the same protocol. Concurrent close requests wait for the lock and re-read the assessment. A confirmed rollback is safe to retry. When the caller loses the close response, replay using the stable key. Inconsistent stored evidence goes to review. Preserve an audit trail of the hold; the review resolution interface remains an owner decision.

## 6. Acceptance cases

Each row is an independent fixture unless it specifies a sequence. Assert the returned status or reason, ending balance, and number of fee debits. These are tests the implementer must supply.

| ID | Given / when | Required result |
|---|---|---|
| A01 | Checking closes at $1,499.99; direct deposits $999.99 | Charge $12 once. End $1,487.99. |
| A02 | Repeat the checking close test with (balance, deposits) of ($1,500, $999.99), ($1,499.99, $1,000), and ($1,500, $1,000), each in a fresh fixture | All three return WAIVED and retain the starting balance. |
| A03 | Checking closes at $3; neither waiver met | Post one $12 maintenance fee. End −$9. Zero overdraft fees. |
| A04 | Savings closes at $499.99, $500, or $3 | End $494.99, $500, or −$2 respectively. The middle case is WAIVED. Zero overdraft fees in all three. |
| A05 | Checking starts at $20; purchase $20 | Approve. End $0. Zero overdraft fees. A further $1 purchase declines with a reason. |
| A06 | Checking starts at $20; purchase $50; first crossing today | Approve. Record purchase and one $35 fee. End −$65. |
| A07 | After A06 deposit $70 and purchase $10 on the same Chicago date | End −$5. Second fee decision WAIVED for the daily limit. Exactly one overdraft fee on the date. |
| A08 | After A07 deposit $10; purchase $10 just after Chicago midnight | End −$40. One $35 fee on the new date, even if fewer than 24 hours elapsed. |
| A09 | ATM from $100: request $100 or $100.01 in separate fixtures; repeat for savings purchase | Exact amount succeeds at $0. Excess declines with an insufficient-funds reason, leaves $100 and writes no debit. |
| A10 | Period contains $400 and $600 of direct deposits from different sources; closing balance $100 | Waive checking fee. Replace $600 with an ordinary deposit and the result is a $12 charge. |
| A11 | Submit two closes simultaneously for the same account and period; repeat on a waived fixture | Both callers receive the same assessment ID and decision. Exactly one assessment and at most one maintenance debit. |
| A12 | Same period ID has conflicting close metadata, or a fee debit exists without reliable completion evidence | Flag review, return its reason, hold the balance and create no further fee debit. |
| A13 | Force database failure between transaction insert and fee posting in A06 | No purchase or fee survives. Balance remains $20. |
| A14 | Two $50 purchases arrive concurrently against checking at $20 | One approval ending at −$65, one decline. Exactly one purchase and one fee debit. |
| A15 | Under the proposed cutoff convention, checking closes at $100; a $1,000 direct deposit posts at the exact cutoff before the close job runs | Earlier period assesses $12 from $100 of closing balance and zero qualifying deposits. Current balance becomes $1,088. Replay leaves it unchanged. |

## 7. Build order and handoff criteria

1. **Core Java and Maven.** Implement account behavior, immutable contexts, three fee rules, calculator, and service against in-memory repositories. Supply deterministic unit tests for A01–A10, wrong triggers, invalid contexts and a sequential close replay. Demonstrate a purchase and statement close with synthetic data.
2. **Spring Boot API.** Add the HTTP contract around the existing service. Cover success, decline, malformed input, unknown account, waiver, replay and manual-review responses with API tests. Document how to create an account, fund it, and run a close against a seeded period.
3. **PostgreSQL.** Supply repeatable schema migrations, local startup instructions and integration tests against PostgreSQL for A11–A15. Reconcile fixture balances against the sum of posted credits less debits after success, decline, retry and rollback.

For handoff, a second developer must be able to start a clean checkout using the repository README, run the test suite, execute the $20 purchase example, and repeat a statement close without a second fee. Keep the statement cutoff convention, money-input conventions, review resolution procedure and ordinary transaction retry behavior visible in the decision record until the architect settles them.
