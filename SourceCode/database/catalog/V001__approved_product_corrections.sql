-- Apply after catalog import in a dedicated TarPets database. Media is backed by a private mapping.
START TRANSACTION;
UPDATE products SET name = 'Whiskas Junior Chicken Kitten Dry Food 300g',
    description = 'Chicken dry food for kittens aged 2–12 months. 300 g pack.', image_url = '/catalog-media/v1/whiskas-junior-300g'
WHERE name = 'Whiskas Kitten Food 1kg' AND category = 'cat';

UPDATE products SET name = 'Acana Heritage Light & Fit Adult Dog Food 11.4kg',
    description = 'Grain-free Light & Fit dry dog food. 11.4 kg pack.', image_url = '/catalog-media/v1/acana-light-fit-114kg'
WHERE name = 'Acana Adult Dog Food 11kg' AND category = 'dog';

UPDATE products SET name = 'Pawise Cat Socks Mouse with Bell',
    description = 'Pawise Cat Socks mouse toy with a bell and catnip. Colour may vary.', image_url = '/catalog-media/v1/pawise-cat-socks'
WHERE name = 'Jingle Mouse Cat Toy' AND category = 'cat';

UPDATE products SET name = 'Eastland Feathered Suction-Cup Mouse Cat Toy',
    description = 'A feathered toy mouse on a spring with a suction-cup base.', image_url = '/catalog-media/v1/eastland-suction-mouse'
WHERE name = 'Feathered Cat Toy' AND category = 'cat';

UPDATE products SET name = 'Özkan Ahşap Coarse Wood Shavings 3kg',
    description = 'Coarse wood shavings sold by Özkan Ahşap as small-animal bedding. 3 kg.', image_url = '/catalog-media/v1/ozkan-shavings-3kg'
WHERE name = 'Premium Shavings 3kg' AND category = 'rodent';

COMMIT;
