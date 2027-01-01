![Three Body World: tři slunce na drahách nad kostičkovým mořem](docs/banner.jpg)

# Three Body World

[English](README.md) · [Seznam změn](CHANGELOG.md)

**Fabric mod pro přežití, ve kterém světu vládnou tři slunce na chaotických drahách.**

Minecraft Java **1.21.11** · Fabric Loader **0.18.1+** · Fabric API · Java **21** · verze **1.1.0**

Běžný denní cyklus ani měsíc tu nejsou. Tři hvězdy se přitahují podle gravitace tří těles. Jejich poloha rozhoduje, kdy je světlo, a jejich vzdálenost, zda budeš v klidu hospodařit, mrznout, nebo hořet.

> **Zálohuj si svět.** Podnebí mění krajinu: led a sníh tají nebo mizí, voda vysychá, dřevo může shořet.

## Ukázky ze hry

![Denní obloha nad mořem se třemi slunci: žlutým, bílým a červeným](docs/screenshots/three-suns.png)
*Tři slunce na obloze najednou: Alfa (žluté, nízko vlevo), Gamma (bílé, nahoře) a Beta (červené, vpravo; na denní obloze působí růžově).*

Další snímky jsou z anglické verze hry, mod je přeložený i do češtiny.

![Noční jezero s nápisem Approaching: Hot Era](docs/screenshots/era-forecast.png)
*Nová éra se ohlásí předem. V chatu se dozvíš, co od ní čekat.*

![Noční jezero v šedém oparu s nápisem Hot Era a radou Leather cap and boots](docs/screenshots/hot-era.png)
*Nastala horká éra: krajinu zahalí opar a nápověda poradí, co si obléknout.*

![Noční les s hořícími stromy a trávou vyschlou na hlínu](docs/screenshots/firestorm-night.png)
*Spalující žár po setmění: poslední požáry dohasínají a tráva vyschla na hlínu.*

## Instalace

Potřebuješ Minecraft Java Edition **1.21.11** a Javu **21** (oficiální launcher má vlastní).

### Hra pro jednoho hráče

1. Nainstaluj [Fabric Loader](https://fabricmc.net/use/installer/) **0.18.1 nebo novější** pro Minecraft 1.21.11.
2. Stáhni [Fabric API](https://modrinth.com/mod/fabric-api/versions?g=1.21.11) pro verzi 1.21.11. Mod je sestavený proti 0.141.4+1.21.11.
3. Stáhni `three-body-world-1.1.0.jar` ze stránky [Releases](https://github.com/ZimaDaniel/three-body-world/releases). Soubor `-sources` nestahuj, není to hratelný mod.
4. Oba soubory JAR vlož do složky `mods`:
   - Windows: `%appdata%\.minecraft\mods`
   - macOS: `~/Library/Application Support/minecraft/mods`
   - Linux: `~/.minecraft/mods`
5. Spusť hru s profilem Fabric. Při prvním vstupu do světa dostaneš příručku.

### Hra pro více hráčů

Mod je potřeba na **serveru i u hráčů**. Fabric API a Three Body World vlož do složky `mods` na Fabric serveru i u každého hráče, všude ve stejné verzi.

### Odebrání modu

Odstraň JAR ze složky `mods`. Původní slunce, měsíc a počasí se vrátí, ale krajina, kterou už podnebí změnilo, změněná zůstane. Nech si proto zálohu z doby před instalací.

## Obloha

- Tři slunce: **Alfa** (největší, žluté, nejsilnější), **Beta** (nejmenší, červené, nejslabší), **Gamma** (střední, bílé).
- Jejich pohyb se simuluje, není naskriptovaný. Každý seed světa soustavu natočí jinak.
- Den trvá, dokud je nad obzorem některé slunce. Dny a noci jsou proto různě dlouhé.
- Zdánlivá velikost slunce ukazuje, jak je blízko.
- Každé slunce má vlastní záři při východu a západu. Měsíc není.
- Hodiny sledují hlavní slunce, senzor denního světla a hoření nestvůr reagují na skutečné světlo hvězd.

## Klimatické éry

O éře rozhoduje součet záření všech tří sluncí (i pod obzorem). Planeta reaguje pomalu a změnu ohlásí asi 30–60 sekund předem. Ohlášená éra přesto nemusí přijít.

### Stabilní
Bezpečný čas. Život jako ve vanille, v dálce lehký opar. Déšť rychle zatravní holou hlínu. Po velkém horku přijde **bouřka** a tam, kde chybí stromy, vysází nové sazenice. Prší i v savaně, suché zůstávají jen pouště a mesa. Sazenice pod širým nebem rostou třikrát rychleji.

### Chladná
- Místo deště sníh, voda pomalu zamrzá, vzniká tenká sněhová pokrývka.
- Bez kožené zbroje nebo zdroje tepla jsi zpomalený, bez jakékoli zbroje navíc rychleji hladovíš.
- Rostliny nerostou. Nechráněný oheň zhasíná.
- Tvorové venku jsou zpomalení, někteří kostlivci se mění na Stray.
- Viditelný dech, mrazivá mlha, slabý vítr.

### Hluboké zamrznutí
- Mrzneš, pokud nemáš kožené brnění, nestojíš u zdroje tepla nebo nejsi hluboko pod zemí.
- Voda rychle zamrzá, sníh naroste až na celý blok.
- Nechráněná úroda hyne. Kostlivci venku se mění na Stray.
- Kvílivý vítr a hustá mlha.

### Horká
- Holá hlava na ostrém slunci: nevolnost. Voda nebo mléko na čas uleví.
- Bosé nohy na rozpálené zemi: malé poškození. Kovová zbroj se přehřívá a zpomaluje.
- Sníh a led mizí, malé louže se vypařují, rostlinstvo žloutne.
- Rostliny nerostou (třtina a kaktus rostou rychleji). Z uschlých dubů nepadají jablka.
- Creepeři mohou sami vybuchnout; nejdřív běží do vody nebo od břehu.

### Spalující žár
- Přímé denní slunce tě po pár sekundách zapálí. Pomůže odolnost vůči ohni nebo pevný strop. **Sklo nechrání.**
- Mělká voda pálí, hlubší chrání. Vylitá voda se pod širým nebem vypaří a potoky z jediného zdroje vyschnou.
- Tráva schne na hlínu, stromy a dřevěné stavby mohou na přímém slunci vzplanout. V noci nechráněný oheň zhasne. Kmeny bez opory spadnou. Postel chrání své okolí.
- Část kamene se mění v magmu a uzavřený písek v lávu (potom se vrátí; nabraná láva se neobnoví).
- Creepeři vybuchují jeden po druhém a slabě krytý TNT se zapálí.
- Objevují se magma cube, vzácně blaze a velmi vzácně ghast; nic z nich nepadá.
- Předměty na slunci shoří. Ryby a chobotnice u hladiny se uvaří. Zvířata trpí. Nestvůry ve dne hoří.
- Rybaření dává pečenou tresku a lososa.

### Chaos
Horké a mrazivé fáze se střídají po 45–90 sekundách, s varováním 10 sekund předem.
- Horká fáze pálí i v noci. Mrazivá je hluboké zamrznutí.
- **Gravitační anomálie:** vznášíš se ty i okolní tvorové, vypadneš z loďky nebo ze sedla a ze země stoupá hlína, písek, štěrk, sníh a seno. Tvory u hladiny anomálie vyzvedne z vody.
- V okolí hráčů udeří blesky a dochází k výbuchům. Výbuchy jsou vždy aspoň 12 bloků od vody a ledu.
- Místo ghastů přilétají **phantomové**.

## Pravidla přežití

| Oblast | Změna |
|---|---|
| Spánek | Uloží respawn a vynuluje nespavost. Noc ani počasí nepřeskočí. |
| Úkryt | Hluboko pod zemí: aspoň 13 pevných bloků nad hlavou. |
| Zemědělství | Skleník se světlem a hluboké farmy přežijí mráz. Proti žáru je nutná pevná střecha. |
| Kostní moučka | Nefunguje tam, kde podnebí zastavilo růst. |
| Zvířata | Rozmnožování, krmení a snášení vajec jen ve stabilní éře. |
| Vesničané | Mimo stabilní éru a v noci jsou uvnitř. |
| Potulný obchodník | Přichází jen ve stabilní éře. |
| Nájezdy a hlídky | V hlubokém zamrznutí, žáru a chaosu nezačnou. |
| Sněhulák | V horké éře a žáru taje. |
| Kotlíky | Nechráněné zamrzají, rozmrzají a vypařují se. |
| Ice spikes | Led a sníh netají na vodu, sublimují. |
| Blesk do písku | Udělá sklo. |
| Mléko | Postihy z podnebí neléčí. |
| Oživení | Krátká ochrana před podnebím. |
| Nether a End | Beze změny. |

## Co modifikace ve hře mění

Mod nepřidává žádné bloky, předměty ani dimenze. Mění chování **Overworldu**:

| Část hry | Co se mění |
|---|---|
| Obloha | Původní slunce a měsíc nahrazují tři slunce; řídí se jimi barva oblohy, mlha i záře. |
| Světlo | Světlo oblohy, senzor denního světla a hoření nestvůr vycházejí ze světla tří sluncí. |
| Počasí | V chladných érách vynucené sněžení, v horkých jasno; po velkém horku přijde bouřka. |
| Krajina | Voda, led, sníh, půda, kámen, písek, kotlíky a úroda se mění podle éry. |
| Rostliny | Růst a kostní moučka závisí na podnebí; listí a tráva mění v horku barvu. |
| Tvorové | Hoření, zpomalení, proměna kostlivců, rozmnožování, creepeři, nestvůry přivolané podnebím. |
| Hráč | Mráz, horko, vroucí voda, anomálie, 30 sekund ochrany po oživení. |
| Spánek | Nepřeskočí noc ani počasí. |
| Nájezdy, obchodník, rybaření, mléko | Upraveno podle tabulky výše. |

**Ukládá se se světem:** polohy a rychlosti hvězd, rotace planety, aktuální éra, půda změněná horkem a kámen a písek proměněné v magmu nebo lávu. Dráhy po restartu pokračují.

**Herní pravidla:** vypnuté `mobGriefing` zabrání ničení bloků výbuchy v Chaosu. Na obtížnosti Peaceful se nestvůry přivolané podnebím neobjevují.

**Kompatibilita:** mody a shadery, které nahrazují oblohu, mlhu, denní cyklus nebo spánek, mohou s tímto modem kolidovat.

## Příručka a příkazy

Každý hráč dostane při prvním vstupu **Příručku tří sluncí** (česky a anglicky).

Příkazy pro operátory:

```
/climate era status
/climate era set <deep_freeze|cold|stable|heat|firestorm|chaos>
/climate era clear
/climate era phase next    (jen v Chaosu)
/climate era guide         (další výtisk knihy)
```

Vynucená éra se po restartu neukládá.

## Sestavení ze zdrojů

Potřebuješ JDK 21 a přiložený Gradle wrapper:

```bash
./gradlew build
```

JAR modu vznikne v `build/libs/three-body-world-<verze>.jar`. Verzi určuje `mod_version` v `gradle.properties`.

## Hlášení chyb

Založ [issue](https://github.com/ZimaDaniel/three-body-world/issues) a přilož `logs/latest.log` nebo crash report, verze Fabric Loaderu a Fabric API a seznam ostatních modů.

## Autor

**Daniel Zima** · [www.labros.cz](https://www.labros.cz) · [licence MIT](LICENSE) · © 2027
