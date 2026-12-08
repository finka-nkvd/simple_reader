# simple reader

the simplest book reader that looks and works good i could think of

reads fb2, epub, txt, md, html, docx and pdf. opens jpeg, png and webp images

tap the center to open the reader menu and switch between horizontal and vertical page turns

## build

needs jdk 17, gradle 8.7 and android sdk 34

`gradle assembleDebug` builds the app

`gradle assembleDebug -PreaderTestInstall=true` builds a separate test app

`gradle lintRelease assembleRelease` checks and builds release

release is unsigned unless all four signing variables are set:
`READER_KEYSTORE`, `READER_STORE_PASSWORD`, `READER_KEY_ALIAS`,
`READER_KEY_PASSWORD`

## import limits

books and converted text: 64 mib each

archives: 10,000 files, 64 mib per file, 256 mib total

fb2 and docx xml: 16 mib
