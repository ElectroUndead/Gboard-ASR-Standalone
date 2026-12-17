tasks.withType<Jar>().configureEach {
    archiveBaseName.set("gboard-voice-patches")
}

patches {
    about {
        name = "Gboard GigaAM-Dev & Cloud Voice"
        description = "Lightweight offline GigaAM-Dev (transcribe.cpp) and cloud ASR (ElevenLabs, Deepgram, Groq) voice input for Gboard."
        source = "https://github.com/ElectroUndead/gboard-voice-patches"
        author = "ElectroUndead"
        contact = "https://boosty.to/electroundead"
        website = "https://boosty.to/electroundead"
        license = "GPLv3"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}