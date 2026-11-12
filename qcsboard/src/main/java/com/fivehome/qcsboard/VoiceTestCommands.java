package com.fivehome.qcsboard;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converts the spoken commands supported by the integration test to FIVE HOME DSL. */
final class VoiceTestCommands {
    private static final String CONFIRM = "<five_3>(confirm=1)<five_end>";
    private static final String POLITE_ENDING = "(?:줘요?|주세요|줄래요?)?";
    private static final String DIGITS = "영일이삼사오육칠팔구";
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Zs}]+");
    private static final Pattern FINAL_PUNCTUATION = Pattern.compile("[.!?。！？]+$");
    private static final Pattern POWER = Pattern.compile(
            "(조명|불|전등|에어컨|tv|티비|티브이|텔레비전)(?:을|를|은|는)?(?:좀)?(켜|꺼)"
                    + POLITE_ENDING);
    private static final Pattern BLINDS = Pattern.compile(
            "블라인드(?:를|는)?(?:좀)?(열어|닫아)" + POLITE_ENDING);
    private static final Pattern TEMPERATURE = Pattern.compile(
            "에어컨(?:을|은)?(?:온도(?:를|는)?)?(?:좀)?([0-9]{1,3}|[영일이삼사오육칠팔구십]{1,4})"
                    + "(?:도씨|℃|°c|도|°)(?:로)?(?:(?:맞춰|설정해|해|바꿔)"
                    + POLITE_ENDING + ")?");
    private static final Pattern SCENE = Pattern.compile(
            "(외출|수면|영화|귀가|기상)모드(?:를|는)?(?:(?:켜|실행해|시작해|해)"
                    + POLITE_ENDING + ")?");
    private static final Pattern TENS = Pattern.compile("([일이삼사오육칠팔구]?)십([일이삼사오육칠팔구]?)");

    private VoiceTestCommands() {}

    static String toDsl(String recognizedText) {
        String compact = SPACES.matcher(recognizedText.toLowerCase(Locale.ROOT)).replaceAll("");
        compact = FINAL_PUNCTUATION.matcher(compact).replaceFirst("");

        Matcher power = POWER.matcher(compact);
        if (power.matches()) {
            String device = power.group(1);
            int object;
            switch (device) {
                case "불":
                case "조명":
                case "전등":
                    object = 1;
                    break;
                case "에어컨":
                    object = 2;
                    break;
                default:
                    object = 4;
            }
            return deviceCommand(object, power.group(2).equals("켜"));
        }

        Matcher blinds = BLINDS.matcher(compact);
        if (blinds.matches()) {
            return deviceCommand(3, blinds.group(1).equals("열어"));
        }

        Matcher temperature = TEMPERATURE.matcher(compact);
        if (temperature.matches()) {
            int value = parseTemperature(temperature.group(1));
            if (value >= 0) {
                return "<five_1>(object=2, type=1, value=" + value + ")<five_end>";
            }
        }

        Matcher scene = SCENE.matcher(compact);
        if (scene.matches()) {
            switch (scene.group(1)) {
                case "외출": return sceneCommand(1);
                case "수면": return sceneCommand(2);
                case "영화": return sceneCommand(3);
                case "귀가": return sceneCommand(4);
                case "기상": return sceneCommand(5);
            }
        }

        return CONFIRM;
    }

    private static int parseTemperature(String number) {
        char first = number.charAt(0);
        if (first >= '0' && first <= '9') return Integer.parseInt(number);
        Matcher tens = TENS.matcher(number);
        if (tens.matches()) {
            String prefix = tens.group(1);
            String suffix = tens.group(2);
            int high = prefix.isEmpty() ? 1 : DIGITS.indexOf(prefix.charAt(0));
            int low = suffix.isEmpty() ? 0 : DIGITS.indexOf(suffix.charAt(0));
            return high * 10 + low;
        }
        return number.length() == 1 ? DIGITS.indexOf(first) : -1;
    }

    private static String deviceCommand(int object, boolean enabled) {
        return "<five_0>(object=" + object + ", type=" + (enabled ? 1 : 2) + ")<five_end>";
    }

    private static String sceneCommand(int sceneId) {
        return "<five_2>(scene=" + sceneId + ")<five_end>";
    }
}
