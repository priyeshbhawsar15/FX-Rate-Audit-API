The BalticBazaar Currency Conversion Scandal: Build a FX Rate Audit API
The Scenario

BalticBazaar, a fast-growing e-commerce platform serving customers across Estonia, Latvia, Lithuania, Poland, and Sweden, has been using Yuno's payment orchestration platform for 18 months. They process approximately 45,000 transactions monthly across multiple currencies (EUR, PLN, SEK) and settle with merchants in their local currencies.

Last week, their CFO noticed something alarming during a routine financial audit: the foreign exchange (FX) rates applied to certain transactions don't match what their payment service providers (PSPs) claim to have used. In some cases, the discrepancy is 2-3%, which on their monthly payment volume translates to €18,000 in unexplained losses.

BalticBazaar's finance team has been manually spot-checking transactions in spreadsheets, but they need an automated system to audit every multi-currency transaction and flag anomalies. They've escalated to Yuno, asking for a solution that can:

    Compare the FX rates actually applied in transactions against real market rates
    Identify transactions where the markup/spread exceeds acceptable thresholds
    Help them understand which PSPs or routes are applying unfavorable rates

Your mission: Build a backend service that can audit FX conversion accuracy across payment transactions.
Domain Background: Key Concepts

Before diving in, here's what you need to know about currency conversion in payments:
Foreign Exchange (FX) Rates

When a customer pays in one currency (e.g., PLN - Polish złoty) but the merchant receives settlement in another currency (e.g., EUR), someone has to convert the currency. The FX rate is the conversion ratio used.

Example: A customer pays 100 PLN. If the FX rate is 4.5 PLN/EUR, the merchant receives approximately €22.22.
Market Rates vs. Applied Rates

    Market rate (mid-market rate): The "true" exchange rate you'd see on currency markets at a given moment (e.g., from ECB, Bloomberg, or Forex APIs). This is the baseline.
    Applied rate: The actual rate the PSP used to convert the transaction. PSPs typically add a spread or markup on top of the market rate to make money on FX.

Example: Market rate is 4.5 PLN/EUR. The PSP applies 4.6 PLN/EUR (a ~2.2% markup). The merchant gets less EUR than they should at market rate.
FX Spread/Markup

The difference between the market rate and the applied rate, usually expressed as a percentage. A 1-2% spread is common and acceptable; 3%+ is often considered excessive.
Settlement

Settlement is when the PSP transfers funds to the merchant's bank account. Multi-currency settlement means the merchant might receive funds in a different currency than what the customer paid in.
Transaction Flow Example

    Customer in Poland buys a product for 450 PLN
    PSP processes the payment in PLN
    Merchant (based in Germany) wants settlement in EUR
    PSP converts 450 PLN → EUR using their applied rate (say, 4.6 PLN/EUR) = €97.83
    Market rate at transaction time was 4.5 PLN/EUR, which would have been €100
    Merchant loses €2.17 on this one transaction due to FX markup

Multiply this across thousands of transactions, and you see the problem.
Your Task

Build a REST API service that can:

    Ingest transaction data including multi-currency payment details
    Fetch or simulate real market FX rates for the transaction date/time and currency pair
    Calculate the FX spread/markup applied by comparing applied rate vs. market rate
    Flag suspicious transactions where the spread exceeds acceptable thresholds
    Expose API endpoints to query audit results, retrieve flagged transactions, and generate summary statistics

Functional Requirements
Core Requirement 1: Transaction Audit Engine

Your service must be able to analyze a set of multi-currency transactions and determine:

    What FX rate was actually applied (derived from the amounts)
    What the market rate should have been at that time
    The percentage spread/markup
    Whether the transaction should be flagged based on spread thresholds

Expected behavior:

    For each transaction with currency conversion, calculate the applied rate from the input amounts
    Fetch or simulate the market rate for that currency pair at the transaction timestamp
    Compute the spread percentage
    Flag any transaction where spread > 2.5%
    Store audit results (in-memory or persistent storage—your choice)

Acceptance criteria: A reviewer should be able to send transaction data to your service and retrieve audit results showing applied rate, market rate, spread %, and flagged status for each transaction.
Core Requirement 2: Audit Query API

Expose RESTful endpoints that allow BalticBazaar's finance team to:

    Retrieve all flagged transactions (spread > threshold)
    Get audit details for a specific transaction by ID
    Generate summary statistics across all audited transactions:
        Total number of transactions audited
        Number/percentage of flagged transactions
        Average FX spread across all conversions
        Breakdown by currency pair (e.g., PLN→EUR, SEK→EUR)
        Total estimated loss due to excess spread

Expected behavior:

    Endpoints should return well-structured JSON responses
    Summary statistics should be computed dynamically from audit results
    The API should handle queries efficiently even with hundreds of transactions

Acceptance criteria: A reviewer should be able to call your API to get a list of suspicious transactions, look up details for a specific transaction, and retrieve an audit summary with key metrics.
Stretch Goals (Partial completion expected and welcomed)

Stretch Goal A: PSP-Level Comparison
Add the ability to tag transactions by PSP (payment service provider) and compare FX spreads across different PSPs. Which PSP is applying the most favorable rates? Which is the worst offender?

Expected behavior: API can group flagged transactions by PSP and return comparative statistics.

Stretch Goal B: Time-Series Analysis
Identify if FX spreads are getting worse over time for a particular PSP or currency pair. For example, did a PSP suddenly start applying worse rates in the last 30 days?

Expected behavior: API can return trend data showing average spread over time periods (daily, weekly).

Stretch Goal C: Multi-Threshold Severity Levels
Instead of a binary "flagged/not flagged," classify transactions by severity:

    Green: Spread ≤ 1.5% (acceptable)
    Yellow: Spread 1.5-2.5% (borderline)
    Red: Spread > 2.5% (suspicious)

Expected behavior: Audit results include severity level, and query API can filter by severity.
Test Data

You'll need to generate or simulate transaction data to develop and demonstrate your solution. Your test dataset should include:

    At least 150-200 multi-currency transactions
    Currency pairs: At minimum PLN→EUR, SEK→EUR, and EUR→PLN
    Transaction timestamps: Spread across the last 30 days
    Payment amounts in original currency (e.g., customer paid 450 PLN)
    Settled amounts in target currency (e.g., merchant received €97.83)
    PSP identifiers (e.g., "AcquirerX", "PaymentCoY", "ProcessorZ")—use 3-5 fictional PSP names
    Mix of good and bad conversions:
        ~70% should have acceptable spreads (0.5-2%)
        ~20% should have borderline spreads (2-2.5%)
        ~10% should have suspicious spreads (2.5-4%)

For market rates, you can either:

    Use a real FX API (e.g., exchangerate-api.io, fixer.io free tier)
    Simulate/mock historical rates with small realistic variations
    Hardcode representative rates for development

Important: Make sure some transactions have obvious discrepancies so the audit engine has clear cases to flag.
Deliverables

You must submit:

    Working API service with all core endpoints functional
    README with:
        Setup/run instructions
        API documentation (endpoint paths, request/response examples)
        Explanation of your approach to FX spread calculation
        How you sourced or simulated market rates
        Any assumptions you made
    Test data file(s) you used for development (JSON, CSV, or generated via seed script)
    Example API requests demonstrating the core functionality (cURL commands, Postman collection, or HTTP file)

What "Done" Looks Like

A reviewer should be able to:

    Start your service following your README instructions
    Load or seed test transaction data into your system
    Call your audit API to:
        See all flagged transactions with excessive FX spreads
        Look up a specific transaction and see applied rate, market rate, spread %, and flag status
        Get summary statistics showing total audited transactions, flagged count, average spread, loss estimate, etc.
    Understand your approach from clean code and documentation

Your solution will be evaluated on correctness of FX calculations, API design, code quality, and how well you communicate your technical decisions.
Notes

    Focus on the backend service: This is a backend-focused challenge. No UI is required (though you can add a simple one if you like).
    Choose your own stack: Use any language, framework, and database (or in-memory storage) you prefer.
    AI tools are encouraged: Use Claude, Cursor, Copilot, etc. to build faster. We care about the result and your ability to leverage modern tooling.
    2-hour scope: Aim to complete both core requirements in ~90 minutes, then spend remaining time on stretch goals and polish. Partial stretch goal completion is completely fine and expected.

Good luck!
Deliverables

    -Working REST API service with all core endpoints functional (audit ingestion, query flagged transactions, transaction detail lookup, summary statistics)
    -README with setup/run instructions, API documentation (endpoints, request/response examples), explanation of FX spread calculation approach, and how market rates were sourced/simulated
    -Test data file(s) or seed script with 150-200+ multi-currency transactions demonstrating the audit scenarios
    -Example API requests demonstrating core functionality (cURL commands, Postman collection, HTTP file, or equivalent)

Evaluation Criteria
FX Calculation Correctness: Applied rate derived accurately from transaction amounts, market rate fetched/simulated appropriately, spread percentage calculated correctly, flagging logic works as specified25pts
API Design & Functionality: Core endpoints (flagged transactions, transaction detail, summary statistics) work correctly, return well-structured responses, handle edge cases gracefully25pts
Code Quality & Architecture: Clean, readable code with logical separation of concerns, appropriate error handling, sensible data structures, good use of backend patterns20pts
Test Data Quality: Realistic, diverse transaction dataset with appropriate mix of currency pairs, PSPs, timestamps, and good/borderline/suspicious spreads that demonstrate the audit engine10pts
Documentation & Communication: Clear README with setup instructions, API documentation with examples, explanation of technical approach and assumptions, easy for reviewer to run and evaluate15pts
Stretch Goals & Polish: Implementation of PSP comparison, time-series analysis, or severity levels; additional thoughtful features; error handling; API response quality5pts
Total100pts
