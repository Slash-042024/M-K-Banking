# Banking Account & Fee Processing System

Project description and architecture decision record

Prepared for Michael Birkert | December 15, 2026

Status: design in progress. This document records intended behavior and design decisions; it does not claim that the application has been implemented or tested. It accompanies the architecture diagrams.

## 1. Project description and build scope

The Banking Account & Fee Processing System is a Java backend application being designed to process simulated checking and savings activity, maintain account balances, and assess monthly maintenance and overdraft fees. It will distinguish purchases, ATM withdrawals, ordinary deposits, direct deposits, and bank fees so that each operation follows the appropriate business policy.

The fee engine will return an amount, a fee type, a decision status, and an explanation. The service will coordinate account operations and fee posting while keeping calculations separate from persistence. Monthly assessment will use a stable account-and-statement identity to prevent repeated processing from creating duplicate charges.

The purpose is to practice domain modeling, explicit business rules, encapsulation, extensible interfaces, automated testing, and reliable persistence. It is the first substantial project in Mike's financial and healthcare infrastructure portfolio and supports his longer-term interest in backend architecture, consulting, and proprietary software.

### One application, three development milestones

- **Core Java:** Build the account and transaction models, fee evaluation contracts, rule implementations, service workflow, and unit tests. Use simulated data to demonstrate the behavior.
- **Spring Boot API:** Add controllers, request/response models, input validation, and error translation around the existing application behavior.
- **PostgreSQL persistence:** Add stored accounts, transactions and assessments, migrations, database constraints, atomic operations, integration tests, and a repeatable local runtime.

These are milestones within one project. Java 21 and Maven are the working baseline. Spring Boot and PostgreSQL are planned additions; library versions and detailed persistence mappings remain implementation choices.

### Scope boundary

The initial build uses fictional banking policies and synthetic transactions. Live bank connections, real money movement, payment-network authorization, a customer-facing graphical interface, and a full production banking platform are outside the current scope. Statement close means identifying the period and assessing maintenance fees; a customer statement PDF is not yet a requirement.

### Short description for a README

I am developing a Java banking backend that processes simulated checking and savings transactions and evaluates configurable-in-code fee policies. The design separates account behavior, service coordination, independent fee rules, and persistence. Planned capabilities include explainable fee results, statement-period idempotency, a Spring Boot REST API, PostgreSQL storage, and automated tests for thresholds, declines, and repeated processing.

## 2. Confirmed banking policies

### Monthly maintenance

Post the full maintenance fee when it is due, even if available funds are insufficient. A checking account closing at $3 with neither waiver ends at -$9 after the $12 fee. A maintenance debit never triggers an overdraft fee.

- **Checking:** Charge $12 unless the closing balance is at least $1,500 OR qualifying direct deposits total at least $1,000 during the statement period. Either threshold is sufficient; charge only when both are unmet.
- **Savings:** Charge $5 if the closing balance is below $500. A balance of exactly $500 qualifies for the waiver.
- **Measurement:** Use the balance at statement close, before deducting that statement's maintenance fee. Earlier balance dips do not determine the monthly balance waiver.
- **Assessment timing:** Assess on the monthly statement closing date, rather than automatically using calendar month-end.
- **Direct deposits:** All sources of direct deposits qualify. Ordinary deposits and transfers are excluded under the interpretation carried forward from the discussion. Simulated transactions must explicitly identify direct deposits.

### Purchases, withdrawals, and overdrafts

- **Checking purchases:** Permit a purchase when the starting balance is greater than $0, even if the purchase exceeds that balance. Reject new purchases starting at $0 or below. No maximum purchase amount or overdraft depth has yet been specified.
- **ATM withdrawals:** Require funds sufficient to cover the full withdrawal. A withdrawal equal to the balance succeeds and leaves $0.
- **Savings customer withdrawals:** Require sufficient funds; they cannot create a negative balance.
- **Overdraft fee:** Charge $35 when an approved checking purchase crosses from a positive balance to a negative balance, subject to the daily limit.
- **Daily limit:** At most one overdraft fee per account per banking date. The account scope is the working interpretation of the daily limit.
- **Banking time zone:** America/Chicago. The date changes at local midnight; this is not a rolling 24-hour window.
- **Savings maintenance exception:** The $5 maintenance fee may make savings negative. It never causes an overdraft fee. Customer withdrawal restrictions still apply afterward.

### Worked examples

- Checking starts at $20; a $50 purchase leaves -$30. If no overdraft fee has been charged that day, applying $35 leaves -$65. Another purchase while negative is declined.
- Savings starts at $100; a $100 ATM withdrawal succeeds and leaves $0 with no overdraft fee. A $100.01 withdrawal is declined and leaves $100 unchanged.
- Savings closes at $3; applying the $5 maintenance fee leaves -$2, with no overdraft fee.
- Checking closes at $1,200 with $1,000 in period direct deposits; maintenance is waived. At $999.99 in direct deposits, with the same closing balance, $12 is due.

## 3. Domain and responsibility decisions

The decisions below were selected or accepted during the review. The rationales explain their consequences; they are not verbatim quotations from Mike.

### D01 - One Account class with AccountType

Use one Account class and an AccountType enum for CHECKING and SAVINGS. The accounts share fundamental state, while their policies differ. This avoids adding subclasses before distinct structures or behaviors justify them. Account must still enforce the appropriate restrictions for its type.

### D02 - One Transaction model with TransactionType

Use a common transaction model with a type describing the operation. Purchases and ATM withdrawals must be distinguishable because their approval rules differ; direct deposits must be distinguishable for the waiver calculation. Exact enum names and record fields remain proposals. Food, utilities, and bills describe purpose, not whether money enters or leaves the account; a category enum is optional.

### D03 - BigDecimal for monetary values

Use BigDecimal consistently for balances, amounts and fees. This supports decimal arithmetic without binary floating-point representation errors. The type choice is confirmed; scale, input normalization and rounding rules still need explicit agreement. Examples use dollars, with USD-only operation as the current working scope.

### D04 - Account protects balance changes

Keep the balance private and expose operations such as deposit, purchase, ATM withdrawal and fee application. These methods validate and update account state internally. An unrestricted public setBalance method would bypass business restrictions and obscure why a balance changed. Exact method names are illustrative.

### D05 - Service gathers facts; rules evaluate them

BankingService coordinates account operations, obtains relevant history through repositories, prepares evaluation facts, and applies required fees. Fee rules do not retrieve their own history or change accounts. This makes individual rule tests possible using supplied values, without a real database or repository substitute.

### D06 - Persistence and API responsibilities stay separate

The target design places HTTP handling in controllers and storage operations in repositories. The service connects those boundaries with domain operations. This is the working layered design accepted through the review; concrete controllers, repository interfaces and database mappings have not been implemented.

## 4. Fee engine and duplicate-protection decisions

### D07 - Central calculator with independent rules

FeeCalculator coordinates registered FeeRule implementations and collects their decisions. Each rule owns one policy, such as checking maintenance, savings maintenance or overdraft. Adding a rule should usually require an implementation and registration rather than rewriting existing rules. Open/Closed is a design goal, not a guarantee that every future requirement needs no existing-code changes.

### D08 - Explicit triggers and separate immutable contexts

Distinguish TRANSACTION from STATEMENT_CLOSE. StatementFeeContext and TransactionFeeContext share a FeeContext interface and carry facts appropriate to their workflow. This avoids filling one large context with irrelevant or missing fields. Deriving each trigger automatically from the context type is a recommendation; each rule must recognize unsupported contexts safely.

### D09 - One evaluation method

Use the contract: FeeResult evaluate(FeeContext context). A single method checks applicability and eligibility and returns the outcome. Callers do not have to invoke isApplicable before calculate. Rules depend on supplied facts, not service or repository implementations. Invalid required facts must cause an error rather than silently produce a no-fee outcome.

### D10 - Explainable outcomes

- **CHARGE_REQUIRED:** The rule determines a positive fee is due; it has not posted the fee.
- **WAIVED:** The rule is relevant, but a waiver or policy limit prevents charging. The amount is zero.
- **NOT_APPLICABLE:** The account, trigger or operation is outside this rule's scope. The amount is zero.

The proposed FeeResult fields are feeType, status, amount and reason. Representing this as a Java record is recommended. The exact classification of every no-charge edge case still needs to be captured in tests. Assessment processing status is separate from these fee-decision statuses.

### D11 - Stable identity for monthly idempotency

Identify a monthly assessment using accountId + statementPeriodId + assessmentType. The execution timestamp is audit information, not the uniqueness key. Repeating the same completed assessment returns its recorded result without another charge. Record waived outcomes too, so a zero-fee statement is still recognized as processed.

Flag uncertain or inconsistent prior outcomes for manual review and hold further charges. Automatically returning confirmed completed results is the working refinement from the discussion; review tooling and actively processing retries remain open. A proposed FeeAssessment record will preserve identity, processing status, timing and the applicable outcome.

For PostgreSQL, enforce uniqueness and persist the assessment, any fee transaction and balance change together atomically. These are planned safeguards. A read-before-write check alone does not prevent races; the concurrency strategy remains to be designed.

## 5. How the pieces work together and how to test them

### Approved checking purchase

1. Validate the request and load the account.
2. Ask Account to approve and apply the purchase under its balance restrictions.
3. Capture before/after balances, determine the America/Chicago banking date, and obtain that day's overdraft fee count.
4. Supply TransactionFeeContext to FeeCalculator. Rules evaluate the facts and return their decisions.
5. Apply any required fee through Account; record the successful purchase, fee outcome and final balance.

In the database milestone, the read/modify/save workflow needs suitable transaction and concurrency protection. Monthly assessment idempotency does not automatically prevent duplicate purchase requests; transaction-request idempotency is a separate future decision.

### Monthly statement close

1. Identify the account and statement period and construct the stable assessment identity.
2. Return a completed recorded result, or hold uncertain outcomes for review.
3. For a new assessment, obtain the period closing balance and direct-deposit total.
4. Evaluate maintenance rules and retain the applicable account outcome.
5. Apply any required maintenance fee under the account's agreed fee policy.
6. Persist the completed assessment even when the fee is waived; save related changes atomically in the database phase.

### Verification plan

- **Account tests:** Exact-balance withdrawals succeed; insufficient-funds withdrawals fail without modifying the balance; checking purchases require a positive starting balance.
- **Rule tests:** Check both sides of each threshold and exact equality. Cover all four checking OR-waiver combinations, savings fees, daily overdraft limits, wrong triggers and missing required facts.
- **Calculator tests:** Registered rules execute; decisions retain their statuses and reasons; only CHARGE_REQUIRED amounts contribute to charges.
- **Service tests:** Declines stop processing, appropriate contexts are supplied, fees are applied once, repeated statement assessment returns the stored result, and banking dates change correctly at midnight.
- **Persistence tests, later:** Verify uniqueness, rollback of related writes and simultaneous operations against real PostgreSQL behavior.

Tests must check both the reported result and resulting state. The exception-based decline design, including a possible InsufficientFundsException, and injecting Clock for deterministic time tests remain recommendations. No tests are claimed as completed here.

## 6. Recommendations, open decisions, and build order

### Implementation recommendations not yet finalized

- Use in-memory repository implementations for the first working Java milestone.
- Use a small package structure: domain, fee, service and repository; add API and persistence adapters later.
- Use immutable completed transaction records and a Java record for FeeResult.
- Derive the trigger from the context type and inject Clock into the service for time-dependent behavior.
- Use explicit exceptions for invalid inputs and declined operations; translate them at the future API boundary.
- Use unique assessment constraints and atomic writes in PostgreSQL, with a separately chosen account concurrency strategy.

### Decisions to settle before the affected behavior is implemented

- Exact statement-period start/end inclusion and the closing-time cutoff, including purchases occurring at the boundary.
- Money scale, rounding, excessive decimal precision, null values, zero/negative input handling and any currency validation.
- Exact transaction and assessment fields, identifiers, status transitions and account opening/closing behavior.
- What to do when a duplicate request finds an assessment still actively processing, versus an uncertain failed attempt.
- How a manual-review flag is stored and resolved. A review dashboard is not currently part of the agreed build.
- Whether to add purchase limits or an overdraft floor. No cap has been agreed; the current fictional purchase rule can allow a large negative balance.
- Whether transaction requests need their own idempotency keys. The confirmed identity currently addresses monthly maintenance assessment.
- The database locking strategy and how concurrent statement closing, deposits and purchases preserve a consistent view.

### Recommended implementation order

1. AccountType, transaction types, Account operations and boundary tests.
2. FeeStatus, FeeType, FeeResult and the two immutable contexts.
3. FeeRule implementations and isolated policy tests.
4. FeeCalculator and its coordination tests.
5. BankingService with in-memory storage and statement-idempotency tests.
6. A small executable demonstration using synthetic transactions.
7. Spring Boot API, followed by PostgreSQL persistence and integration tests.

This sequence is a recommendation, not a fixed schedule. The architecture should evolve when implementation or tests expose a concrete problem. The immediate goal is a working, understandable core with traceable business behavior.

Developer handoff: [Implementation specification](Banking_Implementation_Specification.md).
