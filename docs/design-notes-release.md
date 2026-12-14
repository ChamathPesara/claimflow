# Design notes: network, reopening, printed documents, deployment
- Network check (R10): once a hospital list has been supplied (admin screen), a cashless claim needs a hospital on it, else 422. With no list supplied the check is skipped, because the client has not sent the list.
- Reopening (R13, Should): only a senior medical officer, with a reason, within 15 days of closing. The claim returns to UNDER_REVIEW (assumed). The amount taken off the balance at final approval is given back, so a new final approval takes it once.
- Authorisation letter: amount is the held amount (or the final amount once approved). Time of issue is fixed at the first print. Rows 6 to 13 are left empty as in the client's format until the client says what they hold. Hospital bill number and the medical officer's registration number are not captured, so they print as blanks to fill.
- Bill processing sheet: printed from the stored bill version, so it always matches the screen.
- Deployment: one Docker image serves the API and the React build. Render demo uses the dev profile (fake data only). Production needs a real user set-up and a token login.
