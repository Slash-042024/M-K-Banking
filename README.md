# MK Banking

A Java backend for simulated checking and savings accounts. The first milestone processes deposits and withdrawals, maintains balances, and explains fee decisions. Later milestones expose the same behavior through a Spring Boot API and persist it in PostgreSQL.

## Start here

1. Unzip the starter and open the folder containing this README and `pom.xml` in IntelliJ IDEA. Import it as a Maven project and select JDK 21.
2. From that folder, run `mvn -version` and check that Maven reports Java 21. Run `mvn test` to resolve the dependencies and check setup. The starter contains package declarations and no tests yet.
3. Read the [implementation specification](docs/Banking_Implementation_Specification.md) for acceptance cases, the [decisions](docs/Banking_Project_Description_and_Decisions.md) for business policies, and the [diagrams](docs/Banking_Architecture_Diagrams.md) to trace a workflow.

## Where code goes

The base package is `dev.michaelbirkert.ironwood`. Maven reads production code from `src/main/java` and tests from `src/test/java`. Keep each test in the same package as the behavior it exercises.

| Package | Responsibility | First example |
|---|---|---|
| `domain` | Own the balance and enforce transaction approval rules. | `Account`, `AccountType` |
| `fee` | Evaluate supplied facts and return a fee amount, status, and reason. | `FeeRule`, `FeeResult` |
| `service` | Coordinate an account operation, fee decision, and posting. | `BankingService` |
| `repository` | Supply and store account state and history. | An account repository with an in-memory implementation |

## First implementation session

Start with the ATM portion of acceptance case **A09**. Create `AccountType.java` and `Account.java` in the domain package and `AccountTest.java` in the matching test package. Fund a checking account with `new BigDecimal("100.00")`. Verify that withdrawing $100 succeeds and leaves $0. In a fresh fixture, verify that withdrawing $100.01 declines, explains insufficient funds, and leaves $100 unchanged. Keeping both cases together checks the exact boundary.

Run `mvn -Dtest=AccountTest test` while developing, then `mvn test` before committing. Continue to the checking-purchase boundary in A05 once the ATM cases pass.
# M-K-Banking
