"""Ajoute une narration (voix neuronale Microsoft « Henri ») à la vidéo de présentation.

Chaque passage est calé sur une scène (changement de légende). Si un passage est plus long
que sa scène, la dernière image de la scène est prolongée (image figée) le temps nécessaire.
Usage : python narrer.py <ffmpeg> <ffprobe> <video source> <video sortie>
"""
import asyncio
import json
import subprocess
import sys
from pathlib import Path

import edge_tts

FFMPEG, FFPROBE, SOURCE, SORTIE = sys.argv[1:5]
ICI = Path(__file__).parent
VOIX = "fr-FR-HenriNeural"
DEBUT = 0.40      # silence avant chaque passage
FIN = 0.60        # silence après chaque passage

# (début de la scène en secondes, texte dit pendant la scène)
SCENES = [
    (0.0, "Bonjour. Voici LiveBid, une plateforme d'enchères en temps réel, répartie, "
          "développée en Java avec RMI, JMS et JNDI."),
    (7.5, "L'application repose sur trois sortes de processus, qui peuvent tourner sur des machines "
          "différentes : des clients JavaFX, un serveur, et un broker de messages ActiveMQ."),
    (15.4, "RMI sert aux commandes qui attendent une réponse, comme enchérir. JMS pousse les événements "
           "vers les clients : un Topic pour les prix en direct, et une file privée par utilisateur pour ses alertes. "
           "Enfin, JNDI permet de trouver le broker et ses destinations par leur nom."),
    (25.8, "Place à la démonstration : Alice à gauche, Bob à droite, chacun avec son propre client."),
    (31.4, "Alice met un vélo aux enchères. Le formulaire vérifie la saisie, puis la demande part par RMI."),
    (36.6, "Le serveur publie l'événement sur le Topic : le vélo apparaît aussitôt chez Bob, "
           "sans qu'il ait rien demandé."),
    (43.2, "Bob enchérit à trois cents dinars. La réponse est immédiate, et Alice voit le prix changer en direct."),
    (49.1, "Carol, une troisième utilisatrice, monte à trois cent vingt. Bob tente trois cent dix : "
           "l'offre est refusée, avec le minimum à respecter."),
    (56.6, "Bob active alors une enchère automatique, avec un maximum secret de quatre cents dinars."),
    (62.6, "Quand Carol propose trois cent cinquante, le serveur répond aussitôt pour Bob, "
           "dans la même opération, sous le verrou de l'enchère."),
    (70.6, "Carol dépasse son maximum : Bob reçoit une alerte privée, par sa file JMS. "
           "Elle l'attendrait même s'il était déconnecté."),
    (78.6, "Nous approchons de la fin. Sur le serveur, chaque offre est vérifiée et appliquée en une seule étape : "
           "deux offres simultanées ne peuvent jamais corrompre l'état. Nos tests le vérifient "
           "avec cinquante threads lancés au même instant."),
    (91.6, "Bob enchérit dans les dix dernières secondes : l'enchère est prolongée. "
           "C'est l'anti-sniping, qui laisse aux autres le temps de répondre."),
    (102.0, "À la clôture, le serveur désigne le gagnant : Bob remporte le vélo, et Alice est prévenue de la vente."),
    (109.0, "Testons maintenant une panne : on arrête brutalement le broker JMS."),
    (114.8, "Le voyant JMS passe au rouge, mais les enchères continuent par RMI : l'offre de Bob est acceptée."),
    (119.6, "Le broker redémarre. Les clients se reconnectent tout seuls, et Alice reçoit le nouveau prix, "
            "sans aucune intervention."),
    (132.9, "Le code, la documentation et deux cent cinquante et un tests automatiques sont sur GitHub. "
            "Merci de votre attention."),
]


def duree(fichier):
    sortie = subprocess.run([FFPROBE, "-v", "error", "-show_entries", "format=duration", "-of", "json", str(fichier)],
                            capture_output=True, text=True, check=True).stdout
    return float(json.loads(sortie)["format"]["duration"])


async def synthetiser():
    for i, (_, texte) in enumerate(SCENES):
        await edge_tts.Communicate(texte, VOIX, rate="+4%").save(str(ICI / f"p{i:02d}.mp3"))


def rogner(i):
    """Enlève le silence au début et à la fin du passage synthétisé."""
    propre = ICI / f"p{i:02d}.wav"
    coupe = "silenceremove=start_periods=1:start_threshold=-50dB:start_silence=0.05"
    subprocess.run([FFMPEG, "-hide_banner", "-loglevel", "error", "-y", "-i", str(ICI / f"p{i:02d}.mp3"),
                    "-af", f"{coupe},areverse,{coupe},areverse", "-ar", "48000", str(propre)], check=True)
    return propre


def main():
    if "--sans-synthese" not in sys.argv:
        asyncio.run(synthetiser())
    total_source = duree(SOURCE)
    bornes = [s for s, _ in SCENES] + [total_source]
    entrees = ["-i", SOURCE]
    filtres, paires, rapport, total = [], [], [], 0.0
    for i in range(len(SCENES)):
        debut, fin = bornes[i], bornes[i + 1]
        voix = rogner(i)
        d = duree(voix)
        longueur = fin - debut
        gel = max(0.0, DEBUT + d + FIN - longueur)
        nouvelle = longueur + gel
        total += nouvelle
        rapport.append(f"scène {i:2d} : {longueur:5.1f} s, voix {d:4.1f} s, image figée {gel:4.1f} s")
        entrees += ["-i", str(voix)]
        filtres.append(f"[0:v]trim=start={debut}:end={fin},setpts=PTS-STARTPTS,"
                       f"tpad=stop_mode=clone:stop_duration={gel:.3f}[v{i}]")
        filtres.append(f"[{i + 1}:a]aresample=48000,adelay={int(DEBUT * 1000)}:all=1,apad,"
                       f"atrim=duration={nouvelle:.3f},asetpts=PTS-STARTPTS[a{i}]")
        paires.append(f"[v{i}][a{i}]")
    filtres.append("".join(paires) + f"concat=n={len(SCENES)}:v=1:a=1[v][a]")
    (ICI / "filtre.txt").write_text(";\n".join(filtres), encoding="utf-8")
    print("\n".join(rapport))
    print(f"durée finale : {total:.1f} s")
    subprocess.run([FFMPEG, "-hide_banner", "-loglevel", "error", "-y", *entrees,
                    "-/filter_complex", str(ICI / "filtre.txt"), "-map", "[v]", "-map", "[a]",
                    "-c:v", "libx264", "-preset", "slow", "-crf", "26", "-tune", "stillimage", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart", SORTIE], check=True)


if __name__ == "__main__":
    main()
