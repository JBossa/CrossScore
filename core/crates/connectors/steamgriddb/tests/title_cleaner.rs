use logros_connector_steamgriddb::clean_title_for_search;

#[test]
fn cleans() {
    let cases = [
        (
            "~Hack~ Super Mario World [Subset - Bonus]",
            "Super Mario World",
        ),
        ("Marvel's Spider-Man 2™", "Marvel's Spider-Man 2"),
        (
            "Like a Dragon: Pirate Yakuza in Hawaii - PS5",
            "Like a Dragon: Pirate Yakuza in Hawaii",
        ),
        ("DEAD OR ALIVE 5 PLUS (PS4)", "DEAD OR ALIVE 5 PLUS"),
        ("  Metro   2033  ", "Metro 2033"),
        ("Some Game PS5", "Some Game"),
        ("™", ""),
        ("Fate/Stay Night", "Fate Stay Night"),
        ("Doom / Doom II", "Doom Doom II"),
        ("Half-Life 2 (PC)", "Half-Life 2"),
        ("Some Game™ (PC)", "Some Game"),
    ];
    for (input, expected) in cases {
        assert_eq!(clean_title_for_search(input), expected, "{input}");
    }
}
