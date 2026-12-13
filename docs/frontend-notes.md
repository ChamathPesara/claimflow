# Frontend notes
- React 18 + TypeScript + Vite. `npm run dev` serves on http://localhost:5173 and proxies /api to the backend on 8080.
- Amounts are typed in rupees, sent as whole paise, and shown with Indian grouping. No calculation happens in the browser.
- Sign-in keeps the credentials in memory only (lost on refresh). Before release, replace it with a login that issues a short-lived token.
- Buttons mirror the allowed stage moves for convenience; the server is the one that refuses.
- Not built yet: admin screens (member file load, non-payable list, room rules), documents, printed PDFs.
