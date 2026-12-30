(() => {
  const labels = {
    'Discover': ['खोजें', 'আবিষ্কার'], 'My Items': ['मेरी वस्तुएँ', 'আমার আইটেম'],
    'My Reports': ['मेरी रिपोर्ट', 'আমার রিপোর্ট'], 'Messages': ['संदेश', 'বার্তা'],
    'Claims': ['दावे', 'দাবি'], 'Alerts': ['सूचनाएँ', 'বিজ্ঞপ্তি'],
    'Dashboard': ['डैशबोर्ड', 'ড্যাশবোর্ড'], 'Sign in': ['साइन इन', 'সাইন ইন'],
    'Report item': ['वस्तु की रिपोर्ट करें', 'আইটেম রিপোর্ট করুন'],
    'Report an item': ['वस्तु की रिपोर्ट करें', 'একটি আইটেম রিপোর্ট করুন'],
    'Browse reports': ['रिपोर्ट देखें', 'রিপোর্ট দেখুন'],
    'Community reports': ['समुदाय की रिपोर्ट', 'কমিউনিটি রিপোর্ট'],
    'Loading reports… The free server may take a minute to start.': ['रिपोर्ट लोड हो रही हैं… सर्वर शुरू होने में थोड़ा समय लग सकता है।', 'রিপোর্ট লোড হচ্ছে… সার্ভার চালু হতে একটু সময় লাগতে পারে।'],
    'Community dashboard': ['समुदाय डैशबोर्ड', 'কমিউনিটি ড্যাশবোর্ড'],
    'Activity across LostLink.': ['LostLink की गतिविधियाँ।', 'LostLink-এর কার্যকলাপ।'],
    'Total reports': ['कुल रिपोर्ट', 'মোট রিপোর্ট'], 'Active lost': ['सक्रिय खोई वस्तुएँ', 'সক্রিয় হারানো আইটেম'],
    'Active found': ['सक्रिय मिली वस्तुएँ', 'সক্রিয় পাওয়া আইটেম'], 'Resolved': ['सुलझाई गई', 'সমাধান হয়েছে'],
    'Notification preferences': ['सूचना प्राथमिकताएँ', 'বিজ্ঞপ্তি পছন্দ'],
    'Enable email notifications': ['ईमेल सूचनाएँ चालू करें', 'ইমেল বিজ্ঞপ্তি চালু করুন'],
    'Email delivery is configured.': ['ईमेल सेवा सेट है।', 'ইমেল পরিষেবা সেট করা আছে।'],
    'Email delivery is not configured on this server.': ['इस सर्वर पर ईमेल सेवा सेट नहीं है।', 'এই সার্ভারে ইমেল পরিষেবা সেট করা নেই।'],
    'Nearby alerts': ['आस-पास की सूचनाएँ', 'কাছাকাছি বিজ্ঞপ্তি'],
    'Use my location': ['मेरी लोकेशन का उपयोग करें', 'আমার অবস্থান ব্যবহার করুন'],
    'Turn off': ['बंद करें', 'বন্ধ করুন'], 'Save nearby alerts': ['आस-पास की सूचनाएँ सहेजें', 'কাছাকাছি বিজ্ঞপ্তি সংরক্ষণ করুন'],
    'Pickup schedule': ['वस्तु वापसी समय-सारणी', 'পিকআপ সময়সূচি'],
    'No pickup requests yet.': ['अभी तक कोई पिकअप अनुरोध नहीं।', 'এখনও কোনো পিকআপ অনুরোধ নেই।'],
    'Arrange pickup': ['वापसी का समय तय करें', 'পিকআপের সময় ঠিক করুন'],
    'Send pickup request': ['पिकअप अनुरोध भेजें', 'পিকআপ অনুরোধ পাঠান'],
    'Accept': ['स्वीकार करें', 'গ্রহণ করুন'], 'Decline': ['अस्वीकार करें', 'প্রত্যাখ্যান করুন'],
    'Cancel': ['रद्द करें', 'বাতিল করুন'], 'Complete': ['पूरा हुआ', 'সম্পন্ন'],
    'Your community reputation': ['आपकी सामुदायिक प्रतिष्ठा', 'আপনার কমিউনিটি সুনাম'],
    'Community reputation': ['सामुदायिक प्रतिष्ठा', 'কমিউনিটি সুনাম'],
    'Community verified': ['समुदाय द्वारा सत्यापित', 'কমিউনিটি যাচাইকৃত'],
    'Sign out': ['साइन आउट', 'সাইন আউট'], 'Search': ['खोजें', 'অনুসন্ধান'],
    'All categories': ['सभी श्रेणियाँ', 'সব বিভাগ'], 'All statuses': ['सभी स्थितियाँ', 'সব অবস্থা'],
    'Newest first': ['नवीनतम पहले', 'নতুনগুলো আগে'], 'Oldest first': ['सबसे पुराने पहले', 'পুরোনো আগে'],
    'Map & nearby': ['नक्शा और आस-पास', 'মানচিত্র ও কাছাকাছি'],
    'Select a point on the map to find nearby reports.': ['आस-पास की रिपोर्ट देखने के लिए नक्शे पर जगह चुनें।', 'কাছাকাছি রিপোর্ট দেখতে মানচিত্রে একটি স্থান বেছে নিন।'],
    'Use my location': ['मेरी लोकेशन का उपयोग करें', 'আমার অবস্থান ব্যবহার করুন'],
    'View report': ['रिपोर्ट देखें', 'রিপোর্ট দেখুন'], 'Save item': ['वस्तु सहेजें', 'আইটেম সংরক্ষণ করুন'],
    'Submit claim': ['दावा भेजें', 'দাবি জমা দিন'], 'Mark resolved': ['सुलझा हुआ चिह्नित करें', 'সমাধান হয়েছে চিহ্নিত করুন'],
    'Possible matches': ['संभावित मेल', 'সম্ভাব্য মিল'], 'No reports found.': ['कोई रिपोर्ट नहीं मिली।', 'কোনো রিপোর্ট পাওয়া যায়নি।'],
    'Loading…': ['लोड हो रहा है…', 'লোড হচ্ছে…'], 'Retry': ['फिर कोशिश करें', 'আবার চেষ্টা করুন'],
    'Email': ['ईमेल', 'ইমেল'], 'Password': ['पासवर्ड', 'পাসওয়ার্ড'],
    'Your name': ['आपका नाम', 'আপনার নাম'], 'Date': ['तारीख', 'তারিখ'],
    'Location': ['स्थान', 'অবস্থান'], 'Category': ['श्रेणी', 'বিভাগ'],
    'Description': ['विवरण', 'বিবরণ'], 'Photo': ['तस्वीर', 'ছবি'],
    'Lost': ['खोया', 'হারানো'], 'Found': ['मिला', 'পাওয়া গেছে'],
    'Other': ['अन्य', 'অন্যান্য'], 'Electronics': ['इलेक्ट्रॉनिक्स', 'ইলেকট্রনিক্স'],
    'Accessories': ['सामान', 'আনুষঙ্গিক'], 'Bags': ['बैग', 'ব্যাগ'],
    'Documents': ['दस्तावेज़', 'নথি'], 'Clothing': ['कपड़े', 'পোশাক']
  };
  const spanish = {
    'Discover':'Explorar','My Items':'Mis artículos','My Reports':'Mis reportes','Messages':'Mensajes',
    'Claims':'Reclamaciones','Alerts':'Alertas','Dashboard':'Panel','Sign in':'Iniciar sesión',
    'Report item':'Reportar artículo','Report an item':'Reportar un artículo','Browse reports':'Ver reportes',
    'Community reports':'Reportes de la comunidad','Loading reports… The free server may take a minute to start.':'Cargando reportes… El servidor gratuito puede tardar un minuto en iniciar.',
    'Community dashboard':'Panel de la comunidad','Activity across LostLink.':'Actividad en LostLink.',
    'Total reports':'Reportes totales','Active lost':'Artículos perdidos activos','Active found':'Artículos encontrados activos',
    'Resolved':'Resuelto','Notification preferences':'Preferencias de notificaciones',
    'Enable email notifications':'Activar notificaciones por correo','Email delivery is configured.':'El envío de correo está configurado.',
    'Email delivery is not configured on this server.':'El envío de correo no está configurado en este servidor.',
    'Nearby alerts':'Alertas cercanas','Use my location':'Usar mi ubicación','Turn off':'Desactivar',
    'Save nearby alerts':'Guardar alertas cercanas','Pickup schedule':'Citas de entrega',
    'No pickup requests yet.':'Aún no hay solicitudes de entrega.','Arrange pickup':'Programar entrega',
    'Send pickup request':'Enviar solicitud de entrega','Accept':'Aceptar','Decline':'Rechazar',
    'Cancel':'Cancelar','Complete':'Completar','Your community reputation':'Tu reputación en la comunidad',
    'Community reputation':'Reputación comunitaria','Community verified':'Verificado por la comunidad',
    'Sign out':'Cerrar sesión','Search':'Buscar','All categories':'Todas las categorías',
    'All statuses':'Todos los estados','Newest first':'Más recientes primero','Oldest first':'Más antiguos primero',
    'Map & nearby':'Mapa y lugares cercanos',
    'Select a point on the map to find nearby reports.':'Selecciona un punto del mapa para encontrar reportes cercanos.',
    'View report':'Ver reporte','Save item':'Guardar artículo','Submit claim':'Enviar reclamación',
    'Mark resolved':'Marcar como resuelto','Possible matches':'Coincidencias posibles',
    'No reports found.':'No se encontraron reportes.','Loading…':'Cargando…','Retry':'Reintentar',
    'Email':'Correo electrónico','Password':'Contraseña','Your name':'Tu nombre','Date':'Fecha',
    'Location':'Ubicación','Category':'Categoría','Description':'Descripción','Photo':'Foto',
    'Lost':'Perdido','Found':'Encontrado','Other':'Otro','Electronics':'Electrónica',
    'Accessories':'Accesorios','Bags':'Bolsas','Documents':'Documentos','Clothing':'Ropa'
  };
  const reverse = new Map();
  for (const [english, values] of Object.entries(labels))
    values.forEach((value, index) => reverse.set(value, [english, index === 0 ? 'hi' : 'bn']));
  for (const [english, value] of Object.entries(spanish)) reverse.set(value, [english, 'es']);
  let language = localStorage.getItem('lostlink-language') || 'en';
  if (!['en', 'hi', 'bn', 'es'].includes(language)) language = 'en';
  const source = text => reverse.get(text)?.[0] || text;
  const translation = original => language === 'hi' ? labels[original]?.[0]
    : language === 'bn' ? labels[original]?.[1] : language === 'es' ? spanish[original] : original;
  function translateText(node) {
    const original = source(node.nodeValue.trim());
    const translated = translation(original) || original;
    if (translated !== node.nodeValue.trim()) node.nodeValue = node.nodeValue.replace(node.nodeValue.trim(), translated);
  }
  function apply(root = document.body) {
    if (!root) return;
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    let node;
    while ((node = walker.nextNode())) {
      if (node.parentElement?.closest('script,style,textarea,[data-no-translate]')) continue;
      translateText(node);
    }
    root.querySelectorAll?.('input[placeholder],textarea[placeholder],button[aria-label],img[alt]').forEach(el => {
      for (const attr of ['placeholder', 'aria-label', 'alt']) {
        if (!el.hasAttribute(attr)) continue;
        const original = source(el.getAttribute(attr));
        el.setAttribute(attr, translation(original) || original);
      }
    });
    document.documentElement.lang = language;
  }
  window.LostLinkI18n = { apply };
  document.addEventListener('DOMContentLoaded', () => {
    const select = document.getElementById('languageSelect');
    if (select) {
      select.value = language;
      select.addEventListener('change', () => {
        language = select.value;
        localStorage.setItem('lostlink-language', language);
        apply();
      });
    }
    apply();
    new MutationObserver(records => records.forEach(record => {
      if (record.type === 'characterData') translateText(record.target);
      else record.addedNodes.forEach(node => { if (node.nodeType === Node.ELEMENT_NODE) apply(node); });
    })).observe(document.body, { childList: true, subtree: true, characterData: true });
  });
})();
