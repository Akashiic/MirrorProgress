// MirrorProgress ✦ Exemplo de crafts por grupo
// Para ativar: renomeie a pasta "_exemplo" para o nome do grupo no config.yml (ex.: "skyblock"),
// tire as // das linhas que quiser usar e use /mp recarregar.
// Nos mundos desse grupo, estas receitas passam por cima das normais. Nos outros, nada muda.

// 1) Item sem craft nenhum neste grupo:
// recipes.remove(<minecraft:ender_eye>);

// 2) O mesmo item com outro craft só aqui: 2 pedregulhos e 1 vara de blaze.
// recipes.addShaped(<minecraft:ender_eye>, [
//     [<minecraft:cobblestone>, <minecraft:blaze_rod>, <minecraft:cobblestone>]]);

// 3) Craft sem formato: 1 terra e 2 pérolas do fim viram um olho do fim.
// recipes.addShapeless(<minecraft:ender_eye>, [<minecraft:dirt>, <minecraft:ender_pearl>, <minecraft:ender_pearl>]);

// 4) Fornalha só deste grupo: areia vira 2 vidros.
// furnace.remove(<minecraft:glass>);
// furnace.addRecipe(<minecraft:glass> * 2, <minecraft:sand>, 0.1);
