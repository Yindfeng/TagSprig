package app.tagsprig;

/** Optional visual descriptions for genre names; every other phrase goes directly to the text encoder. */
final class PhotographyTerms {
    private static final String[][] GENRES = {
            {"纪实摄影", "真实生活事件的现场抓拍"}, {"风景摄影", "自然风景，山川湖泊森林"},
            {"色彩摄影", "鲜艳饱和的色彩对比摄影"}, {"女性摄影", "女性主题的人物与生活摄影"},
            {"蒙太奇摄影", "多张画面拼贴叠加的蒙太奇作品"}, {"抽象摄影", "抽象的几何形状线条与纹理"},
            {"战地摄影", "战地现场纪实照片"}, {"街头摄影", "城市街头的行人，街道与生活瞬间"},
            {"实验摄影", "实验性的摄影，重曝、叠影或光绘"}, {"儿童摄影", "儿童游戏和童年生活的照片"},
            {"动物摄影", "动物和野生动物的照片"}, {"建筑摄影", "建筑物、楼房、古建筑、塔或桥梁"},
            {"商业摄影", "产品广告静物或品牌商品展示"}, {"体育摄影", "运动员在比赛场上的运动照片"},
            {"科技摄影", "科技影像，芯片、仪器或红外成像"}, {"人文摄影", "人们日常生活、文化传统的纪实照片"},
            {"音乐摄影", "音乐家、乐器与舞台演出的照片"}, {"环境摄影", "自然环境、地形与天气的摄影"},
            {"童话故事摄影", "梦幻童话场景的摄影"}, {"海报摄影", "广告海报、平面设计和视觉排版"},
            {"微距摄影", "小物体的微距细节特写"}, {"黛安-阿博特风格", "人物与日常生活环境的纪实肖像"},
            {"萝莉", "可爱风服饰，蝴蝶结、蕾丝或蓬裙的造型"}, {"御姐", "成熟干练气质的时尚穿搭写真"},
            {"学生", "校园学生风格的服饰与场景"}
    };

    static String[] examples() {
        java.util.List<String> choices = new java.util.ArrayList<>(java.util.Arrays.asList("人像摄影", "黑白摄影", "甜美学生"));
        for (String[] genre : GENRES) choices.add(genre[0]);
        return choices.toArray(new String[0]);
    }

    static String prompt(String phrase) {
        for (String[] genre : GENRES) {
            if (phrase.contains(genre[0])) phrase = phrase.replace(genre[0], genre[1]);
        }
        return phrase;
    }
}
