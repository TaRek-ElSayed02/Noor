# Quran text source

- **Text:** Tanzil Quran Text (Uthmani, Version 1.1)
- **Source:** Tanzil Project — https://tanzil.net
- **Download URL used:** https://tanzil.net/pub/download/index.php?quranType=uthmani&outType=txt-2&agree=true
- **Downloaded:** 2026-12-26
- **File in app:** `app/src/main/assets/quran.txt` (verbatim copy, unmodified)
- **SHA-256:** bf4f57b968d03f4131c070b1e285da9be0e0a108a21c910e872801ca273312c8
- **Size:** 1,370,878 bytes (~1.4 MB)

## License / terms (as stated in the file itself)

> Tanzil Quran Text (Uthmani, Version 1.1)
> Copyright (C) 2007-2026 Tanzil Project
> License: Creative Commons Attribution 3.0
>
> TERMS OF USE:
> - Permission is granted to copy and distribute verbatim copies of this
>   text, but CHANGING IT IS NOT ALLOWED.
> - This Quran text can be used in any website or application, provided
>   that its source (Tanzil Project) is clearly indicated, and a link is
>   made to tanzil.net to enable users to keep track of changes.
> - This copyright notice shall be included in all verbatim copies of
>   the text, and shall be reproduced appropriately in all files derived
>   from or containing substantial portion of this text.
>
> Please check updates at: http://tanzil.net/updates/

Compliance notes for the app:
- The text is embedded **verbatim**; do not edit ayah text in code or data.
- The app must clearly indicate the source (Tanzil Project, tanzil.net)
  somewhere visible, e.g. an About / sources screen.
- The copyright/terms footer is kept inside `quran.txt` itself (comment
  lines starting with `#` at the end of the file); parsers should skip
  lines starting with `#`.

## Format

One ayah per line, UTF-8:

```
surah|ayah|text
```

Example: `1|1|بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ`

Note: in this Tanzil Uthmani export, the Basmala is prefixed to the text of
the first ayah of each surah (except Al-Fatiha where it is ayah 1, and
At-Tawbah which has none). Display code should account for that if it wants
to render the Basmala as a separate header.

## Verification (2026-12-26)

- Ayah lines: **6236**
- Surahs present: **114** (1–114, sequential, no gaps; ayah numbering
  sequential within every surah)
- Al-Fatiha: 7 ayahs; Al-Baqarah: 286; An-Nas: 6
- First line: `1|1|بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ`
- Last ayah line: `114|6|مِنَ ٱلْجِنَّةِ وَٱلنَّاسِ`
- No malformed lines.
