# Order saga

The order API persists a request and a next step in the database. A scheduled worker advances
one step per transaction. Inventory reservations, credit changes, ledger entries and
the corresponding state transition are committed together. Multiple replicas can poll
the same database. The database is the durable source of progress.

A worker locks one due order, skipping orders that another worker holds, and applies its
step in that transaction. It locks the stock or credit row, checks the remaining amount and changes it
in the same transaction, so concurrent orders cannot oversell or overdraw. The unique request ID
prevents duplicate orders, and a unique ledger entry per order and type prevents duplicate
charges and refunds. If a step fails, everything it did rolls back. A second transaction
then records the failed attempt, unless the order has moved on in the meantime.

## API

POST `/api/v1/orders` with a client-generated UUID `requestId`, an existing `sku`
and a positive `quantity`. A repeated request ID with the same payload returns the
existing order. A different payload with that ID conflicts. GET
`/api/v1/orders/{id}` to inspect progress. POST `/api/v1/orders/{id}/cancel` to request
compensation of a completed order. Requests require authentication when enabled.

The example charges 100 cents per unit against a single credit account. Provision
inventory and the credit account before submitting orders. Use a controlled
administrative migration or database administration process. The Liquibase
migration creates the schema. See [Database](database.md) for the privileges of the
migration and runtime roles. The feature is
disabled by default. Set `SAGA_ENABLED=true` to enable the API and worker.
The worker polls every second by default. Set `app.saga.poll-delay-ms` to
change the delay.
Set `app.saga.poll-enabled=false` to stop scheduled polling during investigation.

For a new demonstration database, an administrator can provision the following
fixtures after migration. Choose balances and stock appropriate to the environment.

```sql
INSERT INTO saga_inventory(sku, available) VALUES ('DEMO-SKU', 10);
INSERT INTO saga_credit(id, balance_cents) VALUES (1, 10000);
```

For example, submit `{"requestId":"9f5127f8-1ca3-4490-a8b8-398e962b3d06","sku":"DEMO-SKU","quantity":2}`.
Generate a new request ID for each new order and retain it for retries.

## State transitions

```mermaid
stateDiagram-v2
    [*] --> Reserve
    Reserve --> Charge: reserved
    Reserve --> Failed: insufficient inventory
    Charge --> Finish: charged
    Charge --> Release: insufficient credit
    Finish --> Completed
    Completed --> Refund: cancel
    Refund --> Release: refunded
    Release --> Cancelled: cancellation
    Release --> Failed: charge rejected
    Reserve --> ManualReview: retries exhausted
    Charge --> ManualReview: retries exhausted
    Refund --> ManualReview: retries exhausted
    Release --> ManualReview: retries exhausted
```

A cancellation refunds the charge and releases the reservation. Insufficient
credit releases the reservation without a charge. Failed attempts are retried
after one and two seconds. The third failed attempt enters `MANUAL_REVIEW`.
Each ledger
entry is unique per order and entry type.

Cancellation can also occur before completion. An unreserved order becomes
cancelled immediately. A reserved order releases stock, and a charged order
refunds before releasing stock. Repeated cancellation returns the existing
state. Orders already failed remain failed.

## Operations

Inspect the order and its ledger and reservation before taking corrective action.
Pause polling across all replicas while investigating a suspected inconsistency.
Do not blindly reset a step after a financial mutation. Check the recorded
transaction and reconcile the account and inventory first. Preserve the audit
trail and use an approved corrective transaction for any adjustment. Resume
polling after verifying the intended state.

For a manual-review order, determine whether the failed step committed any
effects, correct the underlying problem and obtain operational approval for
recovery. The example has no automatic manual-review reset endpoint. If an
approved recovery requires resuming, update the verified step, status,
attempt count and due time in one transaction while polling is paused.
Record the decision and reconcile the ledger and reservation before resuming.

The following read-only queries help locate outstanding work and inspect an order.
Bind the order UUID in place of the parameter using your SQL client.

```sql
SELECT id, request_id, sku, quantity, status, step, attempts, last_error,
       next_attempt_at
FROM saga_orders
WHERE status IN ('PROCESSING', 'CANCELLING', 'MANUAL_REVIEW')
ORDER BY next_attempt_at;

SELECT order_id, entry_type, amount_cents
FROM saga_ledger WHERE order_id = :order_id ORDER BY entry_type;

SELECT order_id, sku, quantity
FROM saga_reservations WHERE order_id = :order_id;

SELECT sku, available FROM saga_inventory WHERE sku = :sku;
SELECT id, balance_cents FROM saga_credit WHERE id = 1;

SELECT order_id,
       SUM(CASE WHEN entry_type = 'CHARGE' THEN amount_cents ELSE 0 END) AS charged,
       SUM(CASE WHEN entry_type = 'REFUND' THEN amount_cents ELSE 0 END) AS refunded
FROM saga_ledger GROUP BY order_id
HAVING SUM(CASE WHEN entry_type = 'REFUND' THEN amount_cents ELSE 0 END)
     > SUM(CASE WHEN entry_type = 'CHARGE' THEN amount_cents ELSE 0 END);
```

This example uses one database for all participants. It does not
provide distributed transactions or external payment integration. Real external
participants need idempotency keys, durable delivery and reconciliation of
ambiguous outcomes. A manual-review order requires an operator decision.
The account balance is shared across orders. Reconciling its absolute value
requires a known opening balance and records of any administrative adjustments.
Run the integration tests against an idle disposable database using
`TEST_DB_URL`, `TEST_DB_USERNAME` and `TEST_DB_PASSWORD`. The tests delete
all saga data and poll globally.
