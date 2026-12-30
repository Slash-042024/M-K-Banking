# Banking Architecture Diagrams

Study edition: December 15, 2026. Based on the architecture discussion with Mike.

Editable Mermaid source. Arrows are dependencies or workflow direction; they do not imply all components exist yet.


## 1. Application responsibilities

Read downward from the entry point. Arrows show calls or dependencies, not database tables.

```mermaid

flowchart TD
    Demo[Java demo runner - Phase 1] --> S[BankingService]
    API[REST controller - Phase 2] --> S
    S -->|request operation| A[Account: enforce restrictions and update balance]
    S -->|immutable context| C[FeeCalculator]
    C -->|evaluate| R[Independent FeeRule implementations]
    S -->|load and save| Repo[Repository interfaces]
    Repo --> M[In-memory storage: proposed first]
    Repo --> DB[PostgreSQL - Phase 3]

```

**Study point:** The service coordinates; the account changes its own balance; rules calculate without database access.

**Phase boundary:** Controllers and PostgreSQL are later milestones in the same project. Repository names and in-memory storage are proposals.


## 2. Domain objects and recorded outcomes

Conceptual model. Suggested fields describe responsibilities; they are not a finalized database schema.

```mermaid

flowchart LR
    A[Account: id, type, private BigDecimal balance] -->|one to many| T[Immutable Transaction records]
    A -->|one to many| F[FeeAssessment: proposed persisted assessment]
    P[StatementPeriod: id, start, close] -->|monthly identity| F
    F -->|records applicable outcome| R[FeeResult: type, status, amount, reason]
    A -.-> E[AccountType enum]
    R -.-> FT[FeeType enum]

```

**Encapsulation:** Public business operations update the private balance. No public setBalance method. Repository persistence is a separate responsibility.

**Important distinction:** FeeResult describes a decision. FeeAssessment records processing and its outcome. Processing status and fee-decision status are different concepts.


## 3. Fee evaluation contract

The common interface keeps the calculator independent of concrete fee rules.

```mermaid

flowchart LR
    S[BankingService] -->|prepares| C[FeeContext interface]
    ST[StatementFeeContext] -. implements .-> C
    TX[TransactionFeeContext] -. implements .-> C
    C -->|input| FC[FeeCalculator]
    FC -->|calls| R[FeeRule.evaluate]
    CR[Checking, savings and overdraft rules] -. implements .-> R
    R --> O[FeeResult: CHARGE_REQUIRED, WAIVED, NOT_APPLICABLE]

```

**Status meaning:** WAIVED means a relevant fee is prevented by a waiver or limit. NOT_APPLICABLE means the account or trigger is outside this rule.

**Design proposal:** Derive the trigger from the context type to prevent mismatches. Missing or invalid required facts are errors, not no-fee results. Final field types remain open.


## 4. Checking purchase workflow

Worked flow: a $50 purchase from $20 may produce -$30, followed by a $35 fee and a -$65 balance.

```mermaid

flowchart TD
    A[Validate request and load checking account] --> B{Starting balance greater than zero?}
    B -->|No| D[Decline; balance unchanged]
    B -->|Yes| P[Account subtracts purchase]
    P --> H[Service builds context with daily fee count]
    H --> N{Overdraft rule: resulting balance below zero?}
    N -->|No| Z[No overdraft charge]
    N -->|Yes| L{Fee already charged today?}
    L -->|Yes| W[WAIVED: daily limit]
    L -->|No| F[Rule returns 35 dollars; service applies fee]
    Z --> Save[Persist operation and balance together]
    W --> Save
    F --> Save

```

**Other operations:** ATM withdrawals and savings withdrawals require full funds. A savings maintenance fee may make savings negative, without an overdraft fee.

**Later database safeguard:** The daily count check alone is not concurrency protection. Serialize relevant account operations or use another atomic guard; choose the locking approach in Phase 3.


## 5. Statement close and idempotency

Stable identity: accountId + statementPeriodId + assessmentType. Runtime timestamps are audit facts.

```mermaid

flowchart TD
    A[Identify account and statement period] --> K[Build stable assessment identity]
    K --> E{Existing assessment?}
    E -->|Completed| R[Return recorded result; do not charge again]
    E -->|Uncertain| M[Hold charges and flag manual review]
    E -->|Absent| F[Gather closing balance and direct deposit total]
    F --> C[Evaluate rules; select applicable account outcome]
    C --> D{Charge required?}
    D -->|Yes| P[Apply fee under account policy]
    D -->|No: waived| W[No deduction; preserve waiver reason]
    P --> S[Save completed assessment and balance changes atomically]
    W --> S

```

**Database phase:** Enforce the stable identity with a unique constraint. Save the assessment, any fee transaction and balance change in one database transaction.

**Posting policy:** Post the full maintenance fee when due. Checking at $3 closes with a $12 fee and ends at -$9 if neither waiver applies. Both checking and savings maintenance fees can take the balance below zero without triggering an overdraft fee.


## 6. Tests follow the responsibilities

Test both the reported outcome and the resulting state. These are planned tests, not executed tests.

```mermaid

flowchart LR
    A[Account tests: approved operations, declines, unchanged state] --> U[Core Java tests without real database]
    R[Rule tests: thresholds, waivers, limits, invalid facts] --> U
    C[Calculator tests: execute rules and preserve results] --> U
    S[Service tests: coordination, retries, midnight boundary] --> U
    DB[Database tests: uniqueness, rollback, concurrency] --> P[PostgreSQL integration tests in Phase 3]

```

**Boundary examples:** Checking: $1,499.99 / $1,500.00; direct deposits: $999.99 / $1,000.00; savings: $499.99 / $500.00. Pair threshold tests with the other checking waiver unmet.

**Implementation proposals:** Use InsufficientFundsException for declines and an injected Clock for deterministic time tests. Exact exception hierarchy and test-library versions remain open.


## Policy reference

- **Checking maintenance:** $12 at statement close; waived if closing balance >= $1,500 OR period direct deposits >= $1,000.

- **Savings maintenance:** $5 at statement close when closing balance < $500. The fee may make savings negative; no overdraft fee.

- **Closing balance:** Use the balance before this statement maintenance fee. Earlier balance dips do not affect this waiver.

- **Direct deposits:** All direct-deposit sources qualify. Ordinary deposits and transfers are excluded under the working interpretation.

- **Checking purchase:** Allow with starting balance > $0, even if purchase exceeds it. Reject at $0 or below. No purchase/overdraft cap has been specified.

- **ATM / savings withdrawal:** Require funds covering the full amount. Exact-balance withdrawal succeeds. A declined operation leaves balance unchanged.

- **Overdraft fee:** $35 for an approved checking purchase crossing from positive to negative; maximum one per local banking date.

- **Banking date:** America/Chicago; local midnight starts a new day. Deposits and bank fees do not trigger purchase overdraft fees.

- **Monthly retries:** Use stable account + statement-period + assessment-type identity. Record waived outcomes as completed assessments too.


## Remaining decisions

- Statement start/end inclusivity and closing-time cutoff.


- Exact validation, money scale and rounding policy.

- Retry handling for actively processing assessments versus uncertain results.

- Database locking/concurrency approach and manual-review operations.


## Proposed package layout

```text

banking/

  domain/

  fee/

  service/

  repository/

```

Later add API and persistence adapters. Exact names, fields, storage implementation, exception hierarchy and injected Clock remain recommendations. These diagrams are design documents, not implemented or tested software.
Developer handoff: [Implementation specification](Banking_Implementation_Specification.md).
