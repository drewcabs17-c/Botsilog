-- Botsilog menu photo setup (run ONCE in Supabase SQL Editor).
-- Safe to re-run (idempotent). Adds:
--   1) botsilog_products.image_url column
--   2) public storage bucket "botsilog-images" (customers can view photos)
--   3) staff-only upload/change/delete policies for that bucket
-- Staff = signed-in users with app_metadata role 'staff' (same as the
-- rest of Botsilog). No existing data is changed or deleted.

alter table public.botsilog_products
  add column if not exists image_url text;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'botsilog-images',
  'botsilog-images',
  true,
  5242880, -- 5 MB max per photo (app/website compress well below this)
  array['image/jpeg', 'image/png', 'image/webp']
)
on conflict (id) do update
  set public = true,
      file_size_limit = 5242880,
      allowed_mime_types = array['image/jpeg', 'image/png', 'image/webp'];

-- Anyone (customers) can view menu photos in this bucket.
drop policy if exists "public can view botsilog images" on storage.objects;
create policy "public can view botsilog images"
  on storage.objects for select
  using (bucket_id = 'botsilog-images');

-- Only Botsilog staff can upload / replace / delete menu photos.
drop policy if exists "staff can upload botsilog images" on storage.objects;
create policy "staff can upload botsilog images"
  on storage.objects for insert to authenticated
  with check (
    bucket_id = 'botsilog-images'
    and (auth.jwt() -> 'app_metadata' ->> 'role') = 'staff'
  );

drop policy if exists "staff can update botsilog images" on storage.objects;
create policy "staff can update botsilog images"
  on storage.objects for update to authenticated
  using (
    bucket_id = 'botsilog-images'
    and (auth.jwt() -> 'app_metadata' ->> 'role') = 'staff'
  )
  with check (
    bucket_id = 'botsilog-images'
    and (auth.jwt() -> 'app_metadata' ->> 'role') = 'staff'
  );

drop policy if exists "staff can delete botsilog images" on storage.objects;
create policy "staff can delete botsilog images"
  on storage.objects for delete to authenticated
  using (
    bucket_id = 'botsilog-images'
    and (auth.jwt() -> 'app_metadata' ->> 'role') = 'staff'
  );
