# Changelog

## [1.12.0] - 2027-01-02

- Riorganizzazione interfaccia (piano UI suite, una app alla volta): menu "Cosa vuoi fare?" in testa con stato sempre visibile (attività, collegamento, elementi selezionati, AdBlock) e sezioni Invia / Ricevi / Utility, una alla volta. Invia e Ricevi riuniscono le sezioni esistenti Passaggio completo, Trasferimento file e Cavo USB come sotto-sezioni; Utility resta AdBlock e cose utili. Prima schermata Invia (azione principale), vecchia Home solo-navigazione rimossa, nessuna funzione rimossa. Stato in memoria cambiando sezione (scroll per sezione, ruolo file, dominio personalizzato AdBlock, categorie e selezione), Indietro coerente (sotto-sezione → passaggio, sezione → Invia, Invia → conferma uscita), chip ed etichette intere a carattere grande, contenuto sopra la navbar di sistema e ingranaggio Aspetto sollevato sopra gli insets. Trasferimenti, QR, hotspot, Wi-Fi Direct, cavo USB/turbo, TV Box senza app, AdBlock e aggiornamenti OTA intatti.

## [1.11.2] - 2026-12-31

- Pannello rapido: pressione lunga sull'ingranaggio flottante apre tema Chiaro/Scuro/Sistema, animazioni on/off + Morbido/Fluido/Vivace e i 4 sfondi con anteprima, con effetto immediato restando sulla sezione corrente; chiusura con tocco fuori, trascino in giù o Indietro, pulsante "Apri Aspetto completo", suggerimento una tantum. Tocco singolo invariato verso Aspetto; trasferimenti e invio a TV Box senza app intatti.

## [1.11.1] - 2026-12-31

- Fix regressione SuiteMotion all'apertura: la prima schermata nasce assestata invece che spostata a destra e tagliata fuori schermo; animazioni al cambio sezione invariate. Test di regressione aggiunto.

## [1.11.0] - 2026-12-31

- SuiteMotion: animazioni interfaccia a molla (preset Morbido/Fluido/Vivace, Fluido predefinito, interruttore in Aspetto), pressione pulsanti/chip/ingranaggio, transizioni tra categorie e Aspetto, espansione card, sfondo Cerchi ridisegnato in Canvas. Sfondo e transizioni si fermano durante il trasferimento; righe delle liste e progresso volutamente non animati. Nessuna funzione cambiata.

## [1.10.5] - 2026-12-24

- Aggiornamenti OTA: sezione Aggiornamenti in Aspetto, controllo manuale via update.json, download con verifica SHA-256/package/firma e conferma Android (niente installazione silenziosa).


## [1.10.4] - 2026-12-21

- Prima pubblicazione pubblica del codice sorgente su GitHub.
- Repository pubblicato con licenza GPL-3.0.
- Le prossime versioni saranno aggiunte qui a ogni aggiornamento.
