# All the Way Transfer

Trasferimento dati **Android → Android** senza account, senza cloud e senza pubblicità: i due telefoni si parlano direttamente in locale.

Installa l'app su entrambi i telefoni, scegli cosa portare sul nuovo e lascia che faccia tutto lei.

## Novità v1.8

- Design comune della suite (come TrascriviLibera/GuidedDebloat): via il
  pulsante Aspetto in alto, ingranaggio flottante quadrato 64dp frosted
  tinta accento Material You in basso a destra; 4 sfondi con anteprima,
  Chiaro/Scuro/Sistema, palette Sistema/fisse, animazione (in pausa
  durante il trasferimento) e intensità vetro. Le vecchie preferenze
  Aspetto vengono migrate senza reset.
- Indietro coerente: Aspetto torna alla modalità di partenza, Ricevi e
  Blocco pubblicità tornano a Invia, da Invia chiede conferma uscita e
  avvisa se un trasferimento è in corso.
- Sezione "Le tue app" (GuidedDebloat, VoceLibera, TrascriviLibera),
  log tecnico copiabile, Info/limiti/licenze. Funzioni di trasferimento
  invariate.

## Cosa trasferisce

Tutto è preselezionato per categoria, con una checklist per deselezionare ciò che non vuoi:

- 📷 Foto, video, media e registrazioni
- 📄 Documenti e note
- 👥 Contatti e calendario — importati automaticamente sul ricevente, con deduplicazione
- 📱 App — anche le **split app complete** (base + tutti gli split originali, firma dello sviluppatore originale mantenuta, nessun bisogno di Play Store o account)
- 💬 WhatsApp — con il metodo del backup locale (`msgstore.db.crypt14/15` + cartella Media), pronto per il ripristino all'avvio di WhatsApp

## Come si collegano i due telefoni

- Stessa rete Wi-Fi
- Wi-Fi Direct
- Hotspot temporaneo creato dal telefono inviante

Il collegamento avviene inquadrando un codice QR; il trasferimento parte in automatico e l'avanzamento è visibile su entrambi i telefoni.

## Extra inclusi

- **Installazione app automatica con Shizuku** (installabile offline dall'app stessa), oppure checklist di installazione manuale senza Shizuku
- **AdBlock integrato** tramite VPN locale con filtri configurabili
- Sezione **"Cose utili"** con rimandi a strumenti consigliati (download dalle fonti ufficiali, nessun binario di terzi incluso oltre a quanto indicato nel file `NOTICE`)
- Interfaccia Material 3 Expressive "suite": ingranaggio flottante quadrato
  in basso a destra per Aspetto (4 sfondi: Minimale Pixel, Cerchi vetro,
  Tech geometrico, Stile PS2 nerd; tema Chiaro/Scuro/Sistema, colori
  Material You o palette fisse, intensità vetro), gesture Indietro coerente
  con conferma uscita, sezione "Le tue app" con le altre app della suite,
  log tecnico copiabile e Info/limiti/licenze

## Requisiti

- Android 8.0 o superiore (minSdk 26, targetSdk 35)
- L'app su entrambi i telefoni

## Limiti noti

- I dati interni delle app (login, sessioni, impostazioni) non si trasferiscono: passano solo gli APK
- SMS e registro chiamate sono esportati in formato leggibile, senza ripristino automatico
- Le note private dei produttori possono richiedere esportazione o cloud del produttore
- I moduli dinamici on-demand non scaricati sul telefono sorgente non possono essere trasferiti
- Il posizionamento diretto dei file WhatsApp sul ricevente richiede l'accesso a tutti i file

## Compilazione

Progetto Kotlin / Jetpack Compose. Il repository non include il Gradle wrapper: serve Gradle o Android Studio. La configurazione di firma punta a un keystore privato **fuori** dal repository (mai incluso, vedi `.gitignore`): per compilare una release occorre impostare una propria firma.

## Componenti di terze parti

Vedi il file [`NOTICE`](NOTICE): l'app include senza modifiche l'APK ufficiale di [Shizuku](https://github.com/RikkaApps/Shizuku) (Apache License 2.0) per l'installazione offline, e rimanda senza includerne i binari a Morphe Manager e PixelBoard.

## Licenza

Questo progetto è software libero: puoi ridistribuirlo e/o modificarlo secondo i termini della [GNU General Public License v3.0](LICENSE) pubblicata dalla Free Software Foundation. Chi riusa o modifica il codice deve mantenere la stessa licenza e rendere disponibile il sorgente.

## Pubblicazione GitHub

- Versione corrente: **1.10.4**
- Storico delle versioni: [CHANGELOG.md](CHANGELOG.md)
- Licenza: [GPL-3.0](LICENSE). Chi riusa o modifica il codice deve mantenere il progetto open source secondo i termini della licenza.
- La chiave di firma e le sue password non sono incluse: per compilare una release occorre configurare una propria firma in `keystore.properties` (file escluso da Git).
- Alcuni asset binari non sono inclusi nello snapshot sorgente: vedi [ASSETS.md](ASSETS.md).
