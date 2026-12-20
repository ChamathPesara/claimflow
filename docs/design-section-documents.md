## Documents: accepted files, size limit and required documents

**Allowed files and size limit.** Photos, bills and PDF files are attached to a claim (BRD R15). The server accepts JPEG, PNG and PDF, up to 15 MB per file. The type is read from the first bytes of the file, not from its name (R17): a file whose name and content disagree, or whose content is anything else, is refused with 415, and a file over 15 MB with 413. A document type not on the claim's list is refused with 400. Note: AMT_document_formats.pdf holds only the two printed outputs; the upload rules come from BRD R15 and R17.

**Required documents per claim type (BRD R16).** Each claim type has its own list in the required_document table.
| Claim type | Required documents |
| --- | --- |
| CASHLESS (the only type in Release 1.0 scope) | Discharge summary; Final bill with break-up |
| REIMBURSEMENT | Not in this release (BRD 5.2). A list can be added without code changes. |
The two cashless names are the ones R16 gives; the client's full list is still awaited and is entered on the admin screen.

**Where the gate is.** R16 says a claim cannot move past "finally approved" until every required document is present. The server refuses the move FINALLY_APPROVED to CLOSED, with the missing names in the error. A refused move leaves the stage unchanged and writes no history row. To confirm with the client whether final approval itself should also wait for the documents.

**Storage.** Files are kept in the database (claim_document), each linked to its claim and company; another company's or insurer's claim answers "not found". Nothing is deleted: a replacement is a new row.
