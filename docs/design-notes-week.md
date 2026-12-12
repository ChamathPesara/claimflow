# Design notes: cover, numbering, stages

**Relevant date for cover.** A claim is accepted only if the member has a period of cover that includes the admission date, counted from 00:00 on the start date to 23:59 on the end date (BRD 11.5, 11.6). A member who left and rejoined has one period per row and any period counts.

**Claim number.** `<branch code>/<financial year start>-<end yy>/<6-digit running number>`, for example `HYD1/2026-27/000001`, financial year April to March (assumed, to confirm). A locked counter row per branch and year is used, not a database sequence: a sequence skips numbers when a transaction fails, and auditors check for gaps. The counter is incremented in the same transaction as the claim insert, so a failed registration gives its number back.

**Stages.** REGISTERED, UNDER_REVIEW, QUERY_RAISED, INITIALLY_APPROVED, ENHANCEMENT_REQUESTED, FINAL_BILL_RECEIVED, FINALLY_APPROVED, DENIED, CLOSED, CANCELLED (Dr. Reddy agreed DENIED and CANCELLED as separate stages).
Allowed moves (assumed, to confirm): REGISTERED to UNDER_REVIEW or CANCELLED; UNDER_REVIEW to QUERY_RAISED, INITIALLY_APPROVED, DENIED or CANCELLED; QUERY_RAISED to UNDER_REVIEW or CANCELLED; INITIALLY_APPROVED to ENHANCEMENT_REQUESTED or FINAL_BILL_RECEIVED; ENHANCEMENT_REQUESTED to INITIALLY_APPROVED; FINAL_BILL_RECEIVED to FINALLY_APPROVED or DENIED; FINALLY_APPROVED or DENIED to CLOSED.
Only a senior medical officer may deny; denial and cancellation need a reason. Every accepted move writes a history row with user, branch and time; the history table refuses updates and deletes.
