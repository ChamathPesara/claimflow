# Design notes: documents
- Accepted: PDF, JPEG, PNG, up to 15 MB each. The type is read from the first bytes of the file. A name that disagrees with the content (a .pdf that is really a JPEG) is refused, and so is any other content.
- Required documents are a list per claim type (cashless for now). With no list configured, the built-in two are used: Discharge summary and Final bill with break-up (BRD R16). An admin call replaces the list.
- Reading of R16: "cannot move past finally approved" is built as: a claim cannot go from FINALLY_APPROVED to CLOSED until every required type has a file. The screen shows the checklist throughout. To confirm with Dr. Reddy: should final approval itself also wait for them?
- Files are stored in the database (simple, backed up with it). A larger release would move them to file storage. Nothing is deleted; a replacement is a new row.
