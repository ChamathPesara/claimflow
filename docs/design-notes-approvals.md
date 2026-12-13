# Design notes: approvals, held balance, first response

- Available balance of a family = balance minus held. An approval locks the family row, checks the amount against the available balance, then adds to the held amount. The database also refuses held above balance.
- Initial approval is from UNDER_REVIEW, enhancement approval from ENHANCEMENT_REQUESTED. Both go through the approve call with an amount; a plain stage move to INITIALLY_APPROVED is refused.
- Assumed, to confirm with Dr. Reddy: the Rs. 2,00,000 senior-officer limit applies to the total held including enhancements.
- Denial or cancellation releases the held amount. The final amount replacing the hold (R26) comes with the bill calculation.
- Assumed: first response is the first approval or denial. A query is not a first response; time between a query and the next move out of QUERY_RAISED is left out (BRD 11.8).

# Design notes: final bill
- Order of work: non-payables removed first, then room rent excess, then proportion, then co-pay, then the balance cap.
- Room limit per day: rupee amount as given; percentage of the family sum insured; blank and NO LIMIT mean no limit; SINGLE AC has no rupee limit, and if the room was outside that category the desk enters the single AC rate, which then works as the limit.
- Rule per insurer and admission date from the room_rule table (no row means proportionate). The change request is one DIFFERENCE_ONLY row from 1 December 2026 once the insurer is named.
- Never reduced in proportion: pharmacy, consumables, investigations, lines flagged as implants. Reduced: professional fees, ICU, other (assumed: ICU is an associated charge under the old rule; to confirm).
- Rounding, written once: proportionate lines to the nearest paise, co-pay to the nearest rupee, both half up. Final amount is capped at the available balance; the patient pays the rest.
- Non-payable match is the item name as written (ignoring case and extra spaces). A longer list may need name matching rules.
- Final approval replaces the held amount with the final amount and takes it off the balance. Documents (R16) are not yet checked.
