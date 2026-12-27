# Botsilog

Online ordering website for **Botsilog** — *silog silog mo diha!*
313 San Roque St., Poblacion, Albuera, Leyte · Monday–Sunday 4pm–12mn · Delivery available

**Live site:** https://drewcabs17-c.github.io/Botsilog/

Customers browse the menu, order for pickup or delivery, and track their
order by order number + mobile number. No payment is taken online; staff
confirm the order and record Cash/GCash/Bank payments in Staff admin.
Orders, stock, and payments are stored in Supabase (`botsilog_*` tables).

## Setup

1. **Database:** In the existing Supabase project (same one as Sibugay),
   open **SQL Editor → New query**, paste all of `supabase/schema.sql`,
   and click **Run**. This creates the `botsilog_*` tables, security
   rules, ordering/tracking functions, and seeds the 37-item menu.
   Safe to re-run; it does not reset live stock. The existing staff
   email/password login works for Botsilog admin.
2. **GitHub Pages:** Repo **Settings → Pages** → Source:
   **Deploy from a branch** → Branch: **main** → Folder: **/(root)** → Save.
3. **Test:** Place a test order on the live site, track it, sign in as
   Staff, record a payment, and complete the order.

The Android app (`Botsilog.apk`, package `com.botsilog.app`) opens this
same site, so website and app share one database.

<!-- Pages deployment trigger: 2026-12-27 -->
