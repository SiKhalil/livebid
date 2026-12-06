"""Monte la vidéo de présentation avec une voix enregistrée (la vôtre) et des sous-titres en direct.

1. Découpe l'enregistrement en passages (bornes mesurées dans le fichier, une par scène).
2. Améliore la voix : coupe des graves inutiles, réduction du souffle, présence, compression,
   dé-essage, légère accélération (sans changer la hauteur), puis volume normalisé (-16 LUFS).
3. Cale chaque passage sur sa scène ; si la voix est plus longue que la scène, l'image est figée.
4. Remplace la bande de légende du bas par des sous-titres « en direct » : chaque mot s'allume
   au moment où il est prononcé (temps réparti sur les moments de parole du passage).

Usage : python monter-voix.py <ffmpeg> <ffprobe> <vidéo source> <voix> <vidéo sortie>
"""
import json
import re
import subprocess
import sys
from pathlib import Path

FFMPEG, FFPROBE, SOURCE, VOIX, SORTIE = sys.argv[1:6]
TRAVAIL = Path(SORTIE).parent / "montage-voix"
TRAVAIL.mkdir(exist_ok=True)

VITESSE = 1.08    # légère accélération : reste naturel
DEBUT = 0.35      # silence avant chaque passage
FIN = 0.55        # silence après chaque passage
BANDE_Y = 970     # haut de la bande de légende de la vidéo source
FOND_BANDE = "0x0F1829"

# (début de la scène dans la vidéo source, début et fin du passage dans l'enregistrement, texte dit)
SCENES = [
    (0.0, 0.00, 9.47, "Bonjour. Voici LiveBid, une plateforme d'enchères en temps réel, répartie, "
                      "développée en Java avec RMI, JMS et JNDI."),
    (7.5, 9.88, 20.41, "L'application repose sur trois sortes de processus, qui peuvent tourner sur des machines "
                       "différentes : des clients JavaFX, un serveur, et un broker de messages ActiveMQ."),
    (15.4, 20.86, 38.39, "RMI sert aux commandes qui attendent une réponse, comme enchérir. JMS pousse les événements "
                         "vers les clients : un Topic pour les prix en direct, et une file privée par utilisateur "
                         "pour ses alertes. Enfin, JNDI permet de trouver le broker et ses destinations par leur nom."),
    (25.8, 40.79, 45.25, "Place à la démonstration : Alice à gauche, Bob à droite, chacun avec son propre client."),
    (31.4, 73.65, 82.49, "Alice met un vélo aux enchères. Le formulaire vérifie la saisie, puis la demande part par RMI."),
    (36.6, 84.49, 91.07, "Le serveur publie l'événement sur le Topic : le vélo apparaît aussitôt chez Bob, "
                         "sans qu'il ait rien demandé."),
    (43.2, 92.15, 98.34, "Bob enchérit à trois cents dinars. La réponse est immédiate, "
                         "et Alice voit le prix changer en direct."),
    (49.1, 99.41, 111.33, "Carol, une troisième utilisatrice, monte à trois cent vingt. Bob tente trois cent dix : "
                          "l'offre est refusée, avec le minimum à respecter."),
    (56.6, 112.32, 117.38, "Bob active alors une enchère automatique, avec un maximum secret de quatre cents dinars."),
    (62.6, 129.58, 138.55, "Quand Carol propose trois cent cinquante, le serveur répond aussitôt pour Bob, "
                           "dans la même opération, sous le verrou de l'enchère."),
    (70.6, 138.96, 147.38, "Carol dépasse son maximum : Bob reçoit une alerte privée, par sa file JMS. "
                           "Elle l'attendrait même s'il était déconnecté."),
    (78.6, 148.42, 163.77, "Nous approchons de la fin. Sur le serveur, chaque offre est vérifiée et appliquée en une "
                           "seule étape : deux offres simultanées ne peuvent jamais corrompre l'état. Nos tests le "
                           "vérifient avec cinquante threads lancés au même instant."),
    (91.6, 164.80, 174.24, "Bob enchérit dans les dix dernières secondes : l'enchère est prolongée. "
                           "C'est l'anti-sniping, qui laisse aux autres le temps de répondre."),
    (102.0, 175.12, 182.14, "À la clôture, le serveur désigne le gagnant : Bob remporte le vélo, "
                            "et Alice est prévenue de la vente."),
    (109.0, 182.69, 186.62, "Testons maintenant une panne : on arrête brutalement le broker JMS."),
    (114.8, 187.05, 193.13, "Le voyant JMS passe au rouge, mais les enchères continuent par RMI : "
                            "l'offre de Bob est acceptée."),
    (119.6, 193.64, 201.40, "Le broker redémarre. Les clients se reconnectent tout seuls, et Alice reçoit le nouveau "
                            "prix, sans aucune intervention."),
    (132.9, 218.46, 226.33, "Le code, la documentation et deux cent cinquante et un tests automatiques sont sur GitHub. "
                            "Merci de votre attention."),
]

AMELIORATION = ",".join([
    "highpass=f=85",                                    # grondements, chocs sur le téléphone
    "afftdn=nr=12:nf=-50:tn=1",                         # souffle de fond
    "equalizer=f=250:t=q:w=1.2:g=-2",                   # moins « boîte »
    "equalizer=f=3200:t=q:w=1.0:g=2.5",                 # présence, intelligibilité
    "equalizer=f=9000:t=h:w=0.7:g=1.5",                 # un peu d'air
    "deesser=i=0.3",
    "acompressor=threshold=-22dB:ratio=3:attack=8:release=120:makeup=3dB",
    f"atempo={VITESSE}",
])


def lancer(*args, sortie=False):
    r = subprocess.run([FFMPEG, "-hide_banner", "-nostats", *args], capture_output=True, text=True,
                       encoding="utf-8", errors="replace")
    if r.returncode:
        raise SystemExit(r.stderr)
    return r.stderr if sortie else None


def duree(fichier):
    s = subprocess.run([FFPROBE, "-v", "error", "-show_entries", "format=duration", "-of", "json", str(fichier)],
                       capture_output=True, text=True, check=True).stdout
    return float(json.loads(s)["format"]["duration"])


def preparer_passage(i, debut, fin):
    """Découpe, améliore, rogne les silences extrêmes ; renvoie (fichier, durée, moments de parole)."""
    f = TRAVAIL / f"v{i:02d}.wav"
    coupe = "silenceremove=start_periods=1:start_threshold=-45dB:start_silence=0.04"
    lancer("-y", "-ss", f"{max(0, debut - 0.12):.2f}", "-to", f"{fin + 0.12:.2f}", "-i", VOIX,
           "-af", f"pan=mono|c0=0.5*c0+0.5*c1,{AMELIORATION},{coupe},areverse,{coupe},areverse",
           "-ar", "48000", str(f))
    d = duree(f)
    texte = lancer("-i", str(f), "-af", "silencedetect=noise=-40dB:d=0.18", "-f", "null", "-", sortie=True)
    silences, debut_sil = [], None
    for ligne in texte.splitlines():
        if m := re.search(r"silence_start: ([\d.]+)", ligne):
            debut_sil = float(m.group(1))
        elif (m := re.search(r"silence_end: ([\d.]+)", ligne)) and debut_sil is not None:
            silences.append((debut_sil, float(m.group(1))))
    parole, t = [], 0.0
    for a, b in silences:
        if a > t:
            parole.append((t, a))
        t = b
    if d > t:
        parole.append((t, d))
    return f, d, parole or [(0.0, d)]


def morceaux_de_texte(texte, maxi=78):
    """Coupe le texte en sous-titres courts, de préférence à la ponctuation."""
    phrases = [p.strip() for p in re.split(r"(?<=[.:;,])\s+", texte) if p.strip()]
    sorties, courant = [], ""
    for p in phrases:
        if courant and len(courant) + 1 + len(p) > maxi:
            sorties.append(courant)
            courant = p
        else:
            courant = f"{courant} {p}".strip()
        while len(courant) > maxi:
            coupe = courant.rfind(" ", 0, maxi)
            sorties.append(courant[:coupe])
            courant = courant[coupe + 1:]
    if courant:
        sorties.append(courant)
    return sorties


def temps_du_caractere(k, total, parole):
    """Position du k-ième caractère (sur total), répartie sur les seuls moments de parole."""
    duree_parole = sum(b - a for a, b in parole)
    cible = duree_parole * k / total
    for a, b in parole:
        if cible <= b - a:
            return a + cible
        cible -= b - a
    return parole[-1][1]


def ass_temps(t):
    cs = int(round(t * 100))
    return f"{cs // 360000}:{cs // 6000 % 60:02d}:{cs // 100 % 60:02d}.{cs % 100:02d}"


def sous_titres(passages):
    """passages : liste (début absolu de la voix, durée, moments de parole, texte)."""
    lignes = []
    for depart, d, parole, texte in passages:
        morceaux = morceaux_de_texte(texte)
        total = sum(len(m) + 1 for m in morceaux)
        k = 0
        bornes = []
        for m in morceaux:
            mots, debut_m = m.split(" "), temps_du_caractere(k, total, parole)
            karaoke, kk = [], k
            for mot in mots:
                t0 = temps_du_caractere(kk, total, parole)
                kk += len(mot) + 1
                t1 = temps_du_caractere(kk, total, parole)
                karaoke.append((mot, t1 - t0))
            fin_m = temps_du_caractere(kk, total, parole)
            bornes.append([debut_m, fin_m, karaoke])
            k = kk
        for j, (a, b, karaoke) in enumerate(bornes):
            # le sous-titre reste affiché jusqu'au suivant (ou un peu après la fin du passage)
            fin_aff = bornes[j + 1][0] if j + 1 < len(bornes) else min(d + 0.5, b + 0.8)
            debut_aff = max(0.0, a - 0.12)
            texte_k = f"{{\\k{int(round(0.12 * 100))}}}" + " ".join(
                f"{{\\kf{max(1, int(round(t * 100)))}}}{mot}" for mot, t in karaoke)
            lignes.append([depart + debut_aff, depart + fin_aff, texte_k])
    # jamais deux sous-titres à la fois (sinon le second est poussé hors de la bande)
    for j in range(len(lignes) - 1):
        lignes[j][1] = min(lignes[j][1], lignes[j + 1][0] - 0.02)
    lignes = [f"Dialogue: 0,{ass_temps(a)},{ass_temps(b)},Direct,,0,0,0,,{t}" for a, b, t in lignes]
    entete = f"""[Script Info]
ScriptType: v4.00+
PlayResX: 1920
PlayResY: 1080
WrapStyle: 0
ScaledBorderAndShadow: yes

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Direct,Segoe UI Semibold,40,&H00FFFFFF,&H00A08C80,&H00291810,&H00000000,0,0,0,0,100,100,0,0,1,0,0,2,60,60,32,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
"""
    return entete + "\n".join(lignes) + "\n"


def main():
    total_source = duree(SOURCE)
    bornes = [s[0] for s in SCENES] + [total_source]
    entrees = ["-i", SOURCE]
    filtres, paires, rapport, passages, t = [], [], [], [], 0.0
    for i, (scene, debut, fin, texte) in enumerate(SCENES):
        fichier, d, parole = preparer_passage(i, debut, fin)
        longueur = bornes[i + 1] - bornes[i]
        gel = max(0.0, DEBUT + d + FIN - longueur)
        nouvelle = longueur + gel
        passages.append((t + DEBUT, d, parole, texte))
        rapport.append(f"scène {i:2d} : {longueur:5.1f} s, voix {d:4.1f} s, image figée {gel:4.1f} s")
        entrees += ["-i", str(fichier)]
        filtres.append(f"[0:v]trim=start={bornes[i]}:end={bornes[i + 1]},setpts=PTS-STARTPTS,"
                       f"tpad=stop_mode=clone:stop_duration={gel:.3f}[v{i}]")
        filtres.append(f"[{i + 1}:a]adelay={int(DEBUT * 1000)}:all=1,apad,"
                       f"atrim=duration={nouvelle:.3f},asetpts=PTS-STARTPTS[a{i}]")
        paires.append(f"[v{i}][a{i}]")
        t += nouvelle
    (TRAVAIL / "direct.ass").write_text(sous_titres(passages), encoding="utf-8")
    filtres.append("".join(paires) + f"concat=n={len(SCENES)}:v=1:a=1[vc][ac]")
    filtres.append(f"[vc]drawbox=x=0:y={BANDE_Y}:w=iw:h=ih-{BANDE_Y}:color={FOND_BANDE}:t=fill,"
                   f"subtitles=direct.ass[v]")
    filtres.append("[ac]loudnorm=I=-16:TP=-1.5:LRA=9,aresample=48000,aformat=channel_layouts=stereo[a]")
    (TRAVAIL / "filtre.txt").write_text(";\n".join(filtres), encoding="utf-8")
    print("\n".join(rapport))
    print(f"durée finale : {t:.1f} s")
    r = subprocess.run([FFMPEG, "-hide_banner", "-loglevel", "error", "-y", *entrees,
                        "-/filter_complex", "filtre.txt", "-map", "[v]", "-map", "[a]",
                        "-c:v", "libx264", "-preset", "slow", "-crf", "24", "-tune", "stillimage",
                        "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart",
                        str(Path(SORTIE).resolve())], cwd=TRAVAIL)
    if r.returncode:
        raise SystemExit(r.returncode)


if __name__ == "__main__":
    main()
