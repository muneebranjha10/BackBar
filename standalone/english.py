"""Use the canonical English navigation labels and Android locale."""
def install(first,second,third):
    enum=first/'lo1.smali'
    enum.write_text(enum.read_text().replace('"es"','"en"'))
    sync=first/'io/github/offlineglass/hook/TargetAppLanguageSync.smali'
    s=sync.read_text()
    # Keep package checks, exclusions, original locale storage and restore on disable.
    i=s.index('    iget-boolean p2, p3, Lkp0;->M0:Z')
    j=s.index('    :catchall_0',i)
    k=s.index('    :cond_4',j)
    end=s.index('    :goto_0',k)
    s=s[:i]+'    const-string p2, "en-US"\n    goto :goto_0\n'+s[j:k]+s[end:]
    sync.write_text(s.replace('"es-US"','"en-US"'))
    path=second/'io/github/offlineglass/hook/adapters/NavigationLabelLocalization.smali'
    s=path.read_text()
    i=s.index('    :cond_2\n',s.index('.method private final localizeBase('))
    j=s.index('.end method',i)
    s=s[:i]+'    :goto_1\n    return-object p2\n    :cond_2\n    return-object v1\n'+s[j:]
    i=s.index('    move-result-object v0',s.index('->localizeBase('))
    j=s.index('.end method',i)
    s=s[:i]+'    move-result-object v0\n    return-object v0\n'+s[j:]
    s=s.replace('Llo1;->g:Llo1;', 'Llo1;->h:Llo1;')
    s=s.replace('    sput-object p1, Lio/github/offlineglass/hook/adapters/NavigationLabelLocalization;->language:', '    sget-object p1, Llo1;->h:Llo1;\n    sput-object p1, Lio/github/offlineglass/hook/adapters/NavigationLabelLocalization;->language:')
    path.write_text(s)
    for name in ('LtThNames','LtWa'):
        path=third/(name+'.smali')
        s=path.read_text()
        for src,dst in [('Inicio','Home'),('Buscar','Search'),('Mensajes','Messages'),('Crear','Create'),('Actividad','Activity'),('Perfil','Profile'),('Novedades','Updates'),('Llamadas','Calls'),('Comunidades','Communities'),('Ajustes','Settings'),(r'T\u00fa','You')]:
            s=s.replace('"'+src+'"','"'+dst+'"')
        path.write_text(s)
